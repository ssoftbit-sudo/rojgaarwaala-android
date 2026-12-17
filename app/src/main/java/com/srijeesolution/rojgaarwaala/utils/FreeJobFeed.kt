package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.ImageData
import com.srijeesolution.rojgaarwaala.data.remote.model.ImageSubItem
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class FreeJobItem(
    val job: ImageData,
    val categoryTitle: String?,
    /** The category's icon URL, shown in the card's round badge. */
    val categoryIcon: String? = null,
)

object FreeJobFeed {
    enum class Filter { ALL, WITH_LOCATION, WITHOUT_LOCATION }
    enum class ViewMode { LIST, TILE }
    enum class Sort { NEWEST, OLDEST }

    /** Tile view shows a short strip per category; View All has the rest. */
    const val TILE_PREVIEW = 5

    fun tilePreview(jobs: List<ImageData>): List<ImageData> = jobs.take(TILE_PREVIEW)

    fun hasCoordinates(job: ImageData): Boolean =
        job.latitude != null && job.longitude != null

    fun hasPlaceText(job: ImageData): Boolean =
        !job.areaName.isNullOrBlank() || !job.location.isNullOrBlank()

    fun hasLocation(job: ImageData): Boolean = hasCoordinates(job) || hasPlaceText(job)

    fun flatten(categories: List<ImageSubItem>): List<FreeJobItem> {
        return categories.flatMap { category ->
            category.images.orEmpty().map { job ->
                FreeJobItem(job = job, categoryTitle = category.title, categoryIcon = category.iconFile)
            }
        }
    }

    fun withLocation(items: List<FreeJobItem>): List<FreeJobItem> =
        items.filter { hasLocation(it.job) }

    fun withoutLocation(items: List<FreeJobItem>): List<FreeJobItem> =
        items.filter { !hasLocation(it.job) }

    fun categoriesWithoutLocation(categories: List<ImageSubItem>): List<ImageSubItem> {
        return categories.mapNotNull { category ->
            val images = category.images.orEmpty().filter { !hasLocation(it) }
            if (images.isEmpty()) null else category.copy(images = images)
        }
    }

    fun companyName(item: FreeJobItem): String {
        return item.job.user?.name?.trim().orEmpty().ifBlank {
            item.categoryTitle?.trim().orEmpty().ifBlank { "Rojgaarwaala" }
        }
    }

    fun salaryLine(job: ImageData): String {
        return job.salaryText?.trim().orEmpty().ifBlank {
            job.offer?.trim().orEmpty()
        }
    }

    fun placeLine(job: ImageData): String {
        return job.areaName?.trim()?.takeIf { it.isNotEmpty() }
            ?: job.location?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""
    }

    /**
     * The district(s) a job is in, for the label on the map button: what the admin
     * picked, else a district named in the place text.
     */
    fun districtLabel(job: ImageData): String {
        val picked = job.districts.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        if (picked.isNotEmpty()) return picked.joinToString(", ")
        val text = listOfNotNull(job.areaName, job.location).joinToString(" ").lowercase()
        if (text.isBlank()) return ""
        return ChhattisgarhDistricts.list.firstOrNull { district ->
            text.contains(district.lowercase()) || text.contains(district.substringBefore('-').lowercase())
        }.orEmpty()
    }

    fun mapGeoUri(job: ImageData): String? =
        mapGeoUri(placeLine(job), job.latitude, job.longitude)

    /** A maps link for a pin, a place name, or both. Null when the job has neither. */
    fun mapGeoUri(place: String?, lat: Double?, lng: Double?): String? {
        val place = place?.trim().orEmpty()
        val query = if (place.isNotBlank()) {
            URLEncoder.encode(place, StandardCharsets.UTF_8.name()).replace("+", "%20")
        } else {
            null
        }
        if (lat != null && lng != null) {
            return if (query != null) "geo:$lat,$lng?q=$query" else "geo:$lat,$lng?q=$lat,$lng"
        }
        if (query == null) return null
        return "geo:0,0?q=$query"
    }

    fun postedKey(job: ImageData): String =
        job.createdAt?.trim().orEmpty().ifBlank { job.publishDate?.trim().orEmpty() }

    fun sortedItems(items: List<FreeJobItem>, sort: Sort): List<FreeJobItem> {
        return when (sort) {
            Sort.NEWEST -> items.sortedByDescending { postedKey(it.job) }
            Sort.OLDEST -> items.sortedBy { postedKey(it.job) }
        }
    }

    fun sortedCategories(categories: List<ImageSubItem>, sort: Sort): List<ImageSubItem> {
        val mapped = categories.map { category ->
            val images = when (sort) {
                Sort.NEWEST -> category.images.orEmpty().sortedByDescending { postedKey(it) }
                Sort.OLDEST -> category.images.orEmpty().sortedBy { postedKey(it) }
            }
            category.copy(images = images)
        }
        return when (sort) {
            Sort.NEWEST -> mapped.sortedByDescending { postedKey(it.images?.firstOrNull() ?: ImageData()) }
            Sort.OLDEST -> mapped.sortedBy { postedKey(it.images?.firstOrNull() ?: ImageData()) }
        }
    }

    fun appendItems(existing: List<FreeJobItem>, incoming: List<FreeJobItem>): List<FreeJobItem> {
        if (existing.isEmpty()) return incoming
        val seen = existing.mapNotNull { it.job.id }.toSet()
        return existing + incoming.filter { it.job.id == null || it.job.id !in seen }
    }

    fun withDistances(items: List<FreeJobItem>, userLat: Double?, userLng: Double?): List<FreeJobItem> {
        if (userLat == null || userLng == null) return items
        return items.map { item ->
            val job = item.job
            if (job.distanceKm != null || job.latitude == null || job.longitude == null) {
                item
            } else {
                item.copy(job = job.copy(distanceKm = JobMapPins.kmBetween(userLat, userLng, job.latitude, job.longitude)))
            }
        }
    }

    fun categoriesWithDistances(
        categories: List<ImageSubItem>,
        userLat: Double?,
        userLng: Double?,
    ): List<ImageSubItem> {
        if (userLat == null || userLng == null) return categories
        return categories.map { category ->
            category.copy(
                images = category.images?.map { job ->
                    if (job.distanceKm != null || job.latitude == null || job.longitude == null) {
                        job
                    } else {
                        job.copy(distanceKm = JobMapPins.kmBetween(userLat, userLng, job.latitude, job.longitude))
                    }
                },
            )
        }
    }

    fun mergeCategories(existing: List<ImageSubItem>, incoming: List<ImageSubItem>): List<ImageSubItem> {
        if (existing.isEmpty()) return incoming
        val merged = existing.associateBy { it.id }.toMutableMap()
        val order = existing.map { it.id }.toMutableList()
        incoming.forEach { category ->
            val key = category.id
            val previous = if (key != null) merged[key] else null
            if (key != null && previous != null) {
                val seen = previous.images.orEmpty().mapNotNull { it.id }.toSet()
                val extra = category.images.orEmpty().filter { it.id == null || it.id !in seen }
                merged[key] = previous.copy(images = previous.images.orEmpty() + extra)
            } else {
                merged[key] = category
                order.add(key)
            }
        }
        return order.mapNotNull { merged[it] }
    }

    fun sameJob(a: ImageData, b: ImageData): Boolean {
        if (a.id != null && b.id != null) {
            return a.id == b.id
        }
        return a.imageUrl == b.imageUrl && a.title == b.title
    }

    fun indexOfJob(jobs: List<ImageData>, job: ImageData): Int {
        val index = jobs.indexOfFirst { sameJob(it, job) }
        return if (index >= 0) index else 0
    }

    fun nextIndex(current: Int, size: Int): Int {
        if (size <= 1) return current.coerceAtLeast(0)
        return (current + 1).mod(size)
    }

    fun previousIndex(current: Int, size: Int): Int {
        if (size <= 1) return current.coerceAtLeast(0)
        return (current - 1).mod(size)
    }

    /** "12 घंटे पहले" from the job's publish (or create) time. */
    fun shortAgo(job: ImageData, now: Long = System.currentTimeMillis()): String =
        ReelText.ago(job.createdAt?.takeIf { it.isNotBlank() } ?: job.publishDate, now)

    /** Posted in the last 2 days: the card shows a red "नया". */
    fun isFresh(job: ImageData, now: Long = System.currentTimeMillis()): Boolean {
        val at = ReelText.parse(job.createdAt?.takeIf { it.isNotBlank() } ?: job.publishDate) ?: return false
        return now - at in 0..(2L * 24 * 60 * 60 * 1000)
    }

    /** "4 km" or "600 मी" for the place pill; empty without a distance. */
    fun shortDistance(km: Double?): String {
        if (km == null || km < 0) return ""
        return if (km < 1.0) Lang.t("${(km * 1000).toInt()} मी", "${(km * 1000).toInt()} m") else "${kotlin.math.round(km).toInt()} km"
    }

    /** "भाठागांव · 4 km": place and distance in one pill. */
    fun placeWithDistance(job: ImageData): String {
        val place = placeLine(job).ifBlank { districtLabel(job) }
        return listOf(place, shortDistance(job.distanceKm)).filter { it.isNotBlank() }.joinToString(" · ")
    }
}
