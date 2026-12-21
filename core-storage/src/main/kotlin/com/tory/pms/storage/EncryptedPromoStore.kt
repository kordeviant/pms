package com.tory.pms.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.tory.pms.parser.DigitNormalizer
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.parser.PromoScorer
import org.json.JSONObject

/**
 * Local-only SQLite repository with AES-256-GCM encrypted promo payloads.
 * Raw SMS bodies are NEVER stored — only parsed discount metadata and SHA-256 dedup hash.
 */
class EncryptedPromoStore(
    context: Context,
    private val scorer: PromoScorer = PromoScorer()
) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), PromoRepository {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_PROMOS (
                $COL_HASH TEXT PRIMARY KEY,
                $COL_MERCHANT_ID TEXT NOT NULL,
                $COL_TARGET_PKG TEXT,
                $COL_RECEIVED_AT INTEGER NOT NULL,
                $COL_USED INTEGER NOT NULL DEFAULT 0,
                $COL_SCORE REAL NOT NULL DEFAULT 0,
                $COL_PAYLOAD_ENC TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_promos_score ON $TABLE_PROMOS($COL_SCORE DESC)")
        db.execSQL("CREATE INDEX idx_promos_pkg ON $TABLE_PROMOS($COL_TARGET_PKG)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Non-destructive migrations belong here for future versions.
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

        val effectivePromo = promo.copy(
            used = existing ?: promo.used,
            score = scorer.score(promo.copy(used = existing ?: promo.used))
        )

        val cv = ContentValues().apply {
            put(COL_HASH, effectivePromo.dedupHash)
            put(COL_MERCHANT_ID, effectivePromo.merchantId)
            put(COL_TARGET_PKG, effectivePromo.targetPackage)
            put(COL_RECEIVED_AT, effectivePromo.receivedAtMs)
            put(COL_USED, if (effectivePromo.used) 1 else 0)
            put(COL_SCORE, effectivePromo.score)
            put(COL_PAYLOAD_ENC, CryptoBox.encrypt(encodePayload(effectivePromo)))
        }

        val rowId = db.insertWithOnConflict(TABLE_PROMOS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return existing == null && rowId != -1L
    }

    @Synchronized
    override fun upsertAll(promos: List<ParsedPromo>): Int {
        var added = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (p in promos) {
                if (upsert(p)) added++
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
            arrayOf(COL_HASH, COL_MERCHANT_ID, COL_TARGET_PKG, COL_RECEIVED_AT, COL_USED, COL_SCORE, COL_PAYLOAD_ENC),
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
                        used = c.getInt(4) == 1,
                        score = c.getDouble(5),
                        encryptedPayload = c.getString(6)
                    )
                }.getOrNull()
                if (decoded != null) results.add(decoded)
            }
        }
        return results
    }

    override fun search(query: String, merchantFilterId: String?): List<ParsedPromo> {
        val norm = DigitNormalizer.normalize(query).lowercase()
        return getAllSorted().filter { promo ->
            val merchantMatch = merchantFilterId.isNullOrBlank() || promo.merchantId == merchantFilterId
            if (!merchantMatch) return@filter false
            if (norm.isBlank()) return@filter true
            promo.merchantName.lowercase().contains(norm) ||
                DigitNormalizer.normalize(promo.merchantNameFa).lowercase().contains(norm) ||
                promo.code.lowercase().contains(norm) ||
                (promo.rawExpiryText?.lowercase()?.contains(norm) == true)
        }
    }

    override fun findBestForPackage(packageName: String): ParsedPromo? {
        val target = packageName.lowercase()
        return getAllSorted().firstOrNull { promo ->
            !promo.used && promo.targetPackage?.lowercase() == target
        }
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
        if (p.maxCap != null) put("maxCap", p.maxCap)
        if (p.minOrder != null) put("minOrder", p.minOrder)
        if (p.rawExpiryText != null) put("rawExpiryText", p.rawExpiryText)
    }.toString()

    private fun decodePromo(
        hash: String,
        merchantId: String,
        targetPkg: String?,
        receivedAt: Long,
        used: Boolean,
        score: Double,
        encryptedPayload: String
    ): ParsedPromo {
        val obj = JSONObject(CryptoBox.decrypt(encryptedPayload))
        val type = runCatching { DiscountType.valueOf(obj.optString("discountType", "UNKNOWN")) }
            .getOrDefault(DiscountType.UNKNOWN)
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
            receivedAtMs = receivedAt,
            used = used,
            score = score
        )
    }

    companion object {
        private const val DB_NAME = "pms_encrypted.db"
        private const val DB_VERSION = 1
        private const val TABLE_PROMOS = "promos"
        private const val COL_HASH = "dedup_hash"
        private const val COL_MERCHANT_ID = "merchant_id"
        private const val COL_TARGET_PKG = "target_pkg"
        private const val COL_RECEIVED_AT = "received_at"
        private const val COL_USED = "used"
        private const val COL_SCORE = "score"
        private const val COL_PAYLOAD_ENC = "payload_enc"
    }
}
