package com.tory.pms.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.tory.pms.parser.DigitNormalizer
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ExpiryConfidence
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.parser.PromoCategory
import com.tory.pms.parser.PromoScorer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local-only SQLite repository with AES-256-GCM encrypted promo payloads.
 * Raw SMS bodies are NEVER stored — only parsed discount metadata, resolved expiry epoch, and SHA-256 dedup hash.
 */
class EncryptedPromoStore(
    context: Context,
    private val scorer: PromoScorer = PromoScorer()
) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), PromoRepository {

    init {
        CryptoBox.init(context.applicationContext)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_PROMOS (
                $COL_HASH TEXT PRIMARY KEY,
                $COL_MERCHANT_ID TEXT NOT NULL,
                $COL_TARGET_PKG TEXT,
                $COL_RECEIVED_AT INTEGER NOT NULL,
                $COL_EXPIRES_AT INTEGER,
                $COL_USED INTEGER NOT NULL DEFAULT 0,
                $COL_SCORE REAL NOT NULL DEFAULT 0,
                $COL_PAYLOAD_ENC TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_promos_score ON $TABLE_PROMOS($COL_SCORE DESC)")
        db.execSQL("CREATE INDEX idx_promos_pkg ON $TABLE_PROMOS($COL_TARGET_PKG)")
        db.execSQL("CREATE INDEX idx_promos_exp ON $TABLE_PROMOS($COL_EXPIRES_AT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE_PROMOS ADD COLUMN $COL_EXPIRES_AT INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_promos_exp ON $TABLE_PROMOS($COL_EXPIRES_AT)")
        }
    }

    @Synchronized
    override fun upsert(promo: ParsedPromo): Boolean {
        val db = writableDatabase
        val existing = db.query(
            TABLE_PROMOS,
            arrayOf(COL_USED),
            "$COL_HASH = ?",
            arrayOf(promo.dedupHash),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) == 1 else null
        }

        val usedFlag = existing ?: promo.used
        val effectivePromo = promo.copy(
            used = usedFlag,
            score = scorer.score(promo.copy(used = usedFlag))
        )

        val cv = ContentValues().apply {
            put(COL_HASH, effectivePromo.dedupHash)
            put(COL_MERCHANT_ID, effectivePromo.merchantId)
            put(COL_TARGET_PKG, effectivePromo.targetPackage)
            put(COL_RECEIVED_AT, effectivePromo.receivedAtMs)
            if (effectivePromo.expiresAtMs != null) {
                put(COL_EXPIRES_AT, effectivePromo.expiresAtMs)
            } else {
                putNull(COL_EXPIRES_AT)
            }
            put(COL_USED, if (effectivePromo.used) 1 else 0)
            put(COL_SCORE, effectivePromo.score)
            put(COL_PAYLOAD_ENC, CryptoBox.encrypt(encodePayload(effectivePromo)))
        }

        val rowId = db.insertWithOnConflict(TABLE_PROMOS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return existing == null && rowId != -1L
    }

    @Synchronized
    override fun existingHashes(): Set<String> {
        val set = HashSet<String>()
        readableDatabase.rawQuery("SELECT $COL_HASH FROM $TABLE_PROMOS", null).use { c ->
            while (c.moveToNext()) {
                set.add(c.getString(0))
            }
        }
        return set
    }

    @Synchronized
    override fun upsertAll(promos: List<ParsedPromo>): Int {
        if (promos.isEmpty()) return 0
        var added = 0
        val existing = existingHashes()
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (p in promos) {
                if (p.dedupHash in existing) continue
                val effective = p.copy(score = scorer.score(p))
                val cv = ContentValues().apply {
                    put(COL_HASH, effective.dedupHash)
                    put(COL_MERCHANT_ID, effective.merchantId)
                    put(COL_TARGET_PKG, effective.targetPackage)
                    put(COL_RECEIVED_AT, effective.receivedAtMs)
                    if (effective.expiresAtMs != null) put(COL_EXPIRES_AT, effective.expiresAtMs) else putNull(COL_EXPIRES_AT)
                    put(COL_USED, if (effective.used) 1 else 0)
                    put(COL_SCORE, effective.score)
                    put(COL_PAYLOAD_ENC, CryptoBox.encrypt(encodePayload(effective)))
                }
                if (db.insertWithOnConflict(TABLE_PROMOS, null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L) {
                    added++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    @Synchronized
    override fun getAllSorted(): List<ParsedPromo> {
        val db = readableDatabase
        val results = ArrayList<ParsedPromo>()
        db.query(
            TABLE_PROMOS,
            arrayOf(COL_HASH, COL_MERCHANT_ID, COL_TARGET_PKG, COL_RECEIVED_AT, COL_EXPIRES_AT, COL_USED, COL_SCORE, COL_PAYLOAD_ENC),
            null,
            null,
            null,
            null,
            "$COL_USED ASC, $COL_SCORE DESC, $COL_RECEIVED_AT DESC"
        ).use { c ->
            while (c.moveToNext()) {
                val decoded = runCatching {
                    decodePromo(
                        hash = c.getString(0),
                        merchantId = c.getString(1),
                        targetPkg = if (c.isNull(2)) null else c.getString(2),
                        receivedAt = c.getLong(3),
                        expiresAt = if (c.isNull(4)) null else c.getLong(4),
                        used = c.getInt(5) == 1,
                        score = c.getDouble(6),
                        encryptedPayload = c.getString(7)
                    )
                }.getOrNull()
                if (decoded != null) results.add(decoded)
            }
        }
        return results
    }

    override fun search(query: String, merchantFilterId: String?, activeOnly: Boolean): List<ParsedPromo> {
        val norm = DigitNormalizer.normalize(query).lowercase()
        val nowMs = System.currentTimeMillis()
        return getAllSorted()
            .filter { promo ->
                if (activeOnly && (!promo.isActive(nowMs) || promo.used)) return@filter false
                val merchantMatch = merchantFilterId.isNullOrBlank() || promo.merchantId == merchantFilterId
                if (!merchantMatch) return@filter false
                if (norm.isBlank()) return@filter true
                promo.merchantName.lowercase().contains(norm) ||
                    DigitNormalizer.normalize(promo.merchantNameFa).lowercase().contains(norm) ||
                    promo.code.lowercase().contains(norm) ||
                    (promo.rawExpiryText?.lowercase()?.contains(norm) == true)
            }
            .sortedByDescending { scorer.score(it, nowMs) }
    }

    override fun findBestForPackage(packageName: String): ParsedPromo? {
        val target = packageName.lowercase()
        val nowMs = System.currentTimeMillis()
        return getAllSorted()
            .filter { promo -> !promo.used && promo.isActive(nowMs) && promo.targetPackage?.lowercase() == target }
            .maxByOrNull { scorer.score(it, nowMs) }
    }

    @Synchronized
    override fun markUsed(dedupHash: String, used: Boolean) {
        val promo = getAllSorted().firstOrNull { it.dedupHash == dedupHash } ?: return
        val updated = promo.copy(used = used)
        val rescore = scorer.score(updated)
        val cv = ContentValues().apply {
            put(COL_USED, if (used) 1 else 0)
            put(COL_SCORE, rescore)
        }
        writableDatabase.update(TABLE_PROMOS, cv, "$COL_HASH = ?", arrayOf(dedupHash))
    }

    @Synchronized
    override fun deleteAll() {
        writableDatabase.delete(TABLE_PROMOS, null, null)
    }

    @Synchronized
    override fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_PROMOS", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun encodePayload(p: ParsedPromo): String = JSONObject().apply {
        put("merchantName", p.merchantName)
        put("merchantNameFa", p.merchantNameFa)
        put("deepLink", p.deepLink)
        put("code", p.code)
        put("discountType", p.discountType.name)
        put("discountValue", p.discountValue)
        put("currency", p.currency)
        put("expiryConfidence", p.expiryConfidence.name)
        put("category", p.category.name)
        put("freeDelivery", p.freeDelivery)
        put("brandSource", p.brandSource)
        if (p.maxUses != null) put("maxUses", p.maxUses)
        if (p.scopeTags.isNotEmpty()) put("scopeTags", JSONArray(p.scopeTags))
        if (p.maxCap != null) put("maxCap", p.maxCap)
        if (p.minOrder != null) put("minOrder", p.minOrder)
        if (p.rawExpiryText != null) put("rawExpiryText", p.rawExpiryText)
    }.toString()

    private fun decodePromo(
        hash: String,
        merchantId: String,
        targetPkg: String?,
        receivedAt: Long,
        expiresAt: Long?,
        used: Boolean,
        score: Double,
        encryptedPayload: String
    ): ParsedPromo {
        val obj = JSONObject(CryptoBox.decrypt(encryptedPayload))
        val type = runCatching { DiscountType.valueOf(obj.optString("discountType", "UNKNOWN")) }
            .getOrDefault(DiscountType.UNKNOWN)
        val confidence = runCatching { ExpiryConfidence.valueOf(obj.optString("expiryConfidence", "UNKNOWN")) }
            .getOrDefault(ExpiryConfidence.UNKNOWN)
        val category = runCatching { PromoCategory.valueOf(obj.optString("category", "GENERAL")) }
            .getOrDefault(PromoCategory.GENERAL)
        val tagsArr = obj.optJSONArray("scopeTags")
        val scopeTags = if (tagsArr != null) {
            (0 until tagsArr.length()).mapNotNull { tagsArr.optString(it).takeIf { s -> s.isNotBlank() } }
        } else {
            emptyList()
        }
        return ParsedPromo(
            dedupHash = hash,
            merchantId = merchantId,
            merchantName = obj.optString("merchantName", merchantId),
            merchantNameFa = obj.optString("merchantNameFa", merchantId),
            targetPackage = targetPkg,
            deepLink = obj.optString("deepLink", ""),
            code = obj.optString("code", ""),
            discountType = type,
            discountValue = obj.optLong("discountValue", 0L),
            currency = obj.optString("currency", "TOMAN"),
            maxCap = if (obj.has("maxCap")) obj.optLong("maxCap") else null,
            minOrder = if (obj.has("minOrder")) obj.optLong("minOrder") else null,
            rawExpiryText = if (obj.has("rawExpiryText")) obj.optString("rawExpiryText") else null,
            expiresAtMs = expiresAt,
            expiryConfidence = confidence,
            category = category,
            freeDelivery = obj.optBoolean("freeDelivery", false),
            maxUses = if (obj.has("maxUses")) obj.optInt("maxUses") else null,
            scopeTags = scopeTags,
            brandSource = obj.optString("brandSource", "unknown"),
            receivedAtMs = receivedAt,
            used = used,
            score = score
        )
    }

    companion object {
        private const val DB_NAME = "pms_encrypted.db"
        private const val DB_VERSION = 2
        private const val TABLE_PROMOS = "promos"
        private const val COL_HASH = "dedup_hash"
        private const val COL_MERCHANT_ID = "merchant_id"
        private const val COL_TARGET_PKG = "target_pkg"
        private const val COL_RECEIVED_AT = "received_at"
        private const val COL_EXPIRES_AT = "expires_at"
        private const val COL_USED = "used"
        private const val COL_SCORE = "score"
        private const val COL_PAYLOAD_ENC = "payload_enc"
    }
}
