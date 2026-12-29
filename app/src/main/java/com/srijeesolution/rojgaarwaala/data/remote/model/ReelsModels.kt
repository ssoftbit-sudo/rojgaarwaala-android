package com.srijeesolution.rojgaarwaala.data.remote.model

import com.google.gson.annotations.SerializedName

/** GET reels: new videos, category videos and, every few, a story (no apply button). */
data class ReelsResponse(
    @SerializedName("status") val status: Boolean? = null,
    @SerializedName("message") val message: String? = null,
    @SerializedName("data") val data: ReelsData? = null,
)

data class ReelsData(
    @SerializedName("seed") val seed: String? = null,
    @SerializedName("items") val items: List<ReelItem>? = null,
    @SerializedName("pagination") val pagination: VideoPagination? = null,
)

data class ReelItem(
    @SerializedName("type") val type: String? = null,
    @SerializedName("id") val id: Int? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("offer") val offer: String? = null,
    @SerializedName("video_url") val videoUrl: String? = null,
    @SerializedName("stream_url") val streamUrl: String? = null,
    @SerializedName("thumbnail") val thumbnail: String? = null,
    @SerializedName("thumbnail_url") val thumbnailUrl: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("media_type") val mediaType: String? = null,
    @SerializedName("link_url") val linkUrl: String? = null,
    @SerializedName("phone_number") val phoneNumber: String? = null,
    @SerializedName("category_id") val categoryId: Int? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("location") val location: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("publish_date") val publishDate: String? = null,
    @SerializedName("can_apply") val canApply: Boolean? = null,
    @SerializedName("is_free_apply") val isFreeApply: Boolean? = null,
    @SerializedName("show_new") val showNew: Boolean? = null,
    @SerializedName("likes") val likes: Int? = null,
    @SerializedName("unlikes") val unlikes: Int? = null,
    @SerializedName("views") val views: Int? = null,
) {
    val isStory get() = type == TYPE_STORY
    val isNew get() = type == TYPE_NEW

    /**
     * Story videos and job videos both play; image stories only show a picture.
     * The direct file is used first: stream_url goes through PHP and starts slowly.
     */
    val playableUrl: String?
        get() = if (isStory) videoUrl?.takeIf { mediaType == "video" } else (videoUrl?.takeIf { it.isNotBlank() } ?: streamUrl)

    val coverUrl: String? get() = imageUrl ?: thumbnailUrl ?: thumbnail

    companion object {
        const val TYPE_NEW = "new"
        const val TYPE_CATEGORY = "category"
        const val TYPE_STORY = "story"
    }
}
