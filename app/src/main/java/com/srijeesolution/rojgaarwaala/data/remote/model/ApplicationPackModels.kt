package com.srijeesolution.rojgaarwaala.data.remote.model

import com.google.gson.annotations.SerializedName

/** GET application-packs: applications left for paid jobs, the packs sold, and what happened. */
data class ApplicationPackResponse(
    @SerializedName("status") val status: Boolean? = false,
    @SerializedName("message") val message: String? = null,
    @SerializedName("data") val data: ApplicationPackInfo? = null,
)

data class ApplicationPackInfo(
    @SerializedName("balance") val balance: Int? = 0,
    @SerializedName("ends_at") val endsAt: String? = null,
    /** Whether the video asked about needs an application from a pack. */
    @SerializedName("requires_payment") val requiresPayment: Boolean? = false,
    @SerializedName("packs") val packs: List<ApplicationPackDto>? = null,
    @SerializedName("history") val history: List<ApplicationPackMove>? = null,
)

data class ApplicationPackDto(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("rupees") val rupees: Int = 0,
    @SerializedName("applications") val applications: Int = 0,
    @SerializedName("valid_days") val validDays: Int = 0,
)

data class ApplicationPackMove(
    @SerializedName("change") val change: Int = 0,
    @SerializedName("reason") val reason: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("note") val note: String? = null,
    @SerializedName("at") val at: String? = null,
)

data class PackOrderRequest(
    @SerializedName("pack_id") val packId: Int? = null,
)
