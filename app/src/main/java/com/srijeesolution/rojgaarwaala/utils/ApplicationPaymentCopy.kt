package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.JobApplicationDto

/**
 * Shared copy and matching for job-application payment state.
 *
 * Pure Kotlin so JVM unit tests can cover the labels used on Apply, Job Status,
 * and Application Status.
 */
object ApplicationPaymentCopy {

  const val PAYMENT_PAID = "paid"
  const val PAYMENT_PENDING = "pending"
  const val PAYMENT_FAILED = "failed"
  const val STATUS_PENDING_PAYMENT = "pending_payment"

  fun isPaid(paymentStatus: String?): Boolean =
    paymentStatus.equals(PAYMENT_PAID, ignoreCase = true)

  fun isFeePaid(paymentStatus: String?, amountPaise: Int?): Boolean {
    return isPaid(paymentStatus) && (amountPaise ?: 0) > 0
  }

  fun needsPayment(paymentStatus: String?, amountPaise: Int?): Boolean {
    val amount = amountPaise ?: 0
    return amount > 0 && !isPaid(paymentStatus)
  }

  fun matchesListing(
    application: JobApplicationDto,
    videoId: Int?,
    scheduledImageId: Int?,
  ): Boolean {
    val video = videoId ?: 0
    val image = scheduledImageId ?: 0
    return (video > 0 && application.videoId == video) ||
      (image > 0 && application.scheduledImageId == image)
  }

  fun rupeesLabel(amountPaise: Int?): String {
    val rupees = (amountPaise ?: 0) / 100
    return "₹$rupees"
  }

  fun listBadge(paymentStatus: String?, amountPaise: Int?): String? {
    return when {
      isPaid(paymentStatus) && (amountPaise ?: 0) > 0 -> "${rupeesLabel(amountPaise)} दिए"
      isPaid(paymentStatus) -> "पैसे दिए"
      paymentStatus.equals(PAYMENT_PENDING, ignoreCase = true) -> "पेमेंट बाक़ी"
      paymentStatus.equals(PAYMENT_FAILED, ignoreCase = true) -> "पेमेंट फ़ेल"
      else -> null
    }
  }

  fun alreadyAppliedTitle(): String = "आपने इस काम पर आवेदन कर दिया है।"

  fun applyPaymentDetail(paymentStatus: String?, amountPaise: Int?): String {
    val amount = rupeesLabel(amountPaise)
    return when {
      isPaid(paymentStatus) -> "पेमेंट: $amount दिए"
      paymentStatus.equals(PAYMENT_FAILED, ignoreCase = true) ->
        "पेमेंट फ़ेल हुआ। आवेदन पूरा करने के लिए $amount दें।"
      else -> "पेमेंट बाक़ी है। आवेदन पूरा करने के लिए $amount दें।"
    }
  }

  fun applicationStatusCopy(status: String?): String {
    return when (status.orEmpty().lowercase()) {
      "applied" -> "बधाई हो! आपका आवेदन चला गया।"
      "under_review" -> "आपका आवेदन देखा जा रहा है।"
      "interview_scheduled" -> "इंटरव्यू तय हुआ। कंपनी आपको Call करेगी।"
      "selected" -> "बधाई हो! आप चुन लिए गए।"
      "rejected" -> "इस बार आवेदन नहीं चुना गया।"
      STATUS_PENDING_PAYMENT -> "पेमेंट बाक़ी है। पेमेंट करके आवेदन पूरा करें।"
      "failed" -> "आवेदन में दिक्कत आई। मदद डेस्क से बात करें।"
      else -> "हाल: ${status.orEmpty().replace('_', ' ')}"
    }
  }

  fun statusPaymentLine(paymentStatus: String?, amountPaise: Int?): String {
    val amount = if ((amountPaise ?: 0) > 0) " (${rupeesLabel(amountPaise)})" else ""
    return when {
      isPaid(paymentStatus) -> "पेमेंट: दिए$amount"
      paymentStatus.equals(PAYMENT_FAILED, ignoreCase = true) -> "पेमेंट: फ़ेल$amount"
      paymentStatus.equals(PAYMENT_PENDING, ignoreCase = true) -> "पेमेंट: बाक़ी$amount"
      paymentStatus.isNullOrBlank() -> ""
      else -> "पेमेंट: ${paymentStatus.replaceFirstChar { it.uppercase() }}$amount"
    }
  }
}
