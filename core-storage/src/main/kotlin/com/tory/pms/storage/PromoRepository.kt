package com.tory.pms.storage

import com.tory.pms.parser.ParsedPromo

interface PromoRepository {
    fun upsert(promo: ParsedPromo): Boolean
    fun upsertAll(promos: List<ParsedPromo>): Int
    fun existingHashes(): Set<String>
    fun getAllSorted(): List<ParsedPromo>
    fun search(query: String, merchantFilterId: String? = null, activeOnly: Boolean = false): List<ParsedPromo>
    fun findBestForPackage(packageName: String): ParsedPromo?
    fun markUsed(dedupHash: String, used: Boolean = true)
    fun deleteAll()
    fun count(): Int
}
