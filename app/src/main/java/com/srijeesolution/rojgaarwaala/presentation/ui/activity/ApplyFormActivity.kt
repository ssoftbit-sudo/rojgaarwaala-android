package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.ApplicationPackInfo
import com.srijeesolution.rojgaarwaala.data.remote.model.JobApplicationDto
import com.srijeesolution.rojgaarwaala.databinding.ActivityApplyFormBinding
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.ApplyViewModel
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.utils.ApplicationPaymentCopy
import com.srijeesolution.rojgaarwaala.utils.ProfileGate
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class ApplyFormActivity : AppCompatActivity() {

  private lateinit var binding: ActivityApplyFormBinding
  private lateinit var viewModel: ApplyViewModel
  private var selectedResumeUri: Uri? = null
  private var videoId: Int = 0
  private var scheduledImageId: Int = 0
  private var jobTitle: String = ""
  private var existingApplication: JobApplicationDto? = null

  @Inject
  lateinit var sharedPrefs: SharedPrefs

  /** Back from the profile without finishing it: back to the job. */
  private val profileForApply = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
    if (!ProfileGate.isComplete(sharedPrefs)) finish()
  }

  private val resumeBuilder = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    val path = result.data?.getStringExtra(ResumeBuilderActivity.EXTRA_PDF_PATH) ?: return@registerForActivityResult
    val file = java.io.File(path).takeIf { it.exists() } ?: return@registerForActivityResult
    selectedResumeUri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    binding.resumeFileName.text = file.name
  }

  private val resumePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
    uri?.let {
      selectedResumeUri = it
      binding.resumeFileName.text = getFileNameFromUri(it) ?: Lang.t("फ़ाइल चुनी गई", "File selected")
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityApplyFormBinding.inflate(layoutInflater)
    setContentView(binding.root)

    viewModel = ViewModelProvider(this)[ApplyViewModel::class.java]

    videoId = intent.getIntExtra("video_id", 0)
    scheduledImageId = intent.getIntExtra("scheduled_image_id", 0)
    jobTitle = JobTitleCopy.forRequest(
      intent.getStringExtra("video_title") ?: intent.getStringExtra("job_title")
    ).orEmpty()

    binding.jobTitle.text = JobTitleCopy.display(jobTitle)

    setupClickListeners()
    observeViewModel()

    // The one place that needs a finished profile.
    if (savedInstanceState == null && !ProfileGate.isComplete(sharedPrefs)) {
      Toast.makeText(this, R.string.profile_required_to_continue, Toast.LENGTH_LONG).show()
      profileForApply.launch(ProfileGate.forApplyIntent(this))
    }
  }

  override fun onResume() {
    super.onResume()
    viewModel.loadExistingForListing(
      videoId = videoId.takeIf { it > 0 },
      scheduledImageId = scheduledImageId.takeIf { it > 0 },
    )
    viewModel.loadPackInfo(videoId)
  }

  /** Before the form is filled: what applying to this job takes. */
  private fun showPackHint(info: ApplicationPackInfo?) {
    val balance = info?.balance ?: 0
    val cheapest = info?.packs?.firstOrNull()
    binding.packHint.text = when {
      info?.requiresPayment != true || ApplicationPaymentCopy.isPaid(existingApplication?.paymentStatus) -> ""
      balance > 0 -> Lang.t("आपके पास $balance आवेदन हैं। इस नौकरी में 1 लगेगा।", "You have $balance applications. This job uses 1.")
      cheapest != null -> Lang.t("यह आवेदन पैक से होगा: ₹${cheapest.rupees} में ${cheapest.applications} नौकरियों में आवेदन।", "This job needs a pack: apply to ${cheapest.applications} jobs for ₹${cheapest.rupees}.")
      else -> ""
    }
    binding.packHint.visibility = if (binding.packHint.text.isNullOrBlank()) View.GONE else View.VISIBLE
  }

  private fun setupClickListeners() {
    binding.backButton.setOnClickListener { finish() }

    binding.buildResumeButton.setOnClickListener {
      resumeBuilder.launch(ResumeBuilderActivity.intent(this))
    }
    binding.selectResumeButton.setOnClickListener {
      resumePicker.launch("*/*")
    }

    binding.submitButton.setOnClickListener {
      submitApplication()
    }

    binding.viewStatusButton.setOnClickListener {
      existingApplication?.id?.let { openStatus(it) }
    }

    binding.payNowButton.setOnClickListener {
      val application = existingApplication ?: return@setOnClickListener
      openPayment(application.id)
    }
  }

  private fun submitApplication() {
    val name = binding.nameInput.text.toString().trim()
    val phone = binding.phoneInput.text.toString().trim()
    val email = binding.emailInput.text.toString().trim()

    if (name.isEmpty() || phone.isEmpty() || email.isEmpty()) {
      Toast.makeText(this, Lang.t("सब जानकारी भरें", "Fill in all details"), Toast.LENGTH_SHORT).show()
      return
    }

    if (selectedResumeUri == null) {
      Toast.makeText(this, Lang.t("रिज़्यूमे लगाएँ", "Attach your resume"), Toast.LENGTH_SHORT).show()
      return
    }

    if (videoId <= 0 && scheduledImageId <= 0) {
      Toast.makeText(this, Lang.t("काम की जानकारी नहीं मिली", "Job details are missing"), Toast.LENGTH_SHORT).show()
      return
    }

    val info = viewModel.packInfo.value
    val balance = info?.balance ?: 0
    if (info?.requiresPayment == true && balance > 0) {
      AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
        .setTitle(Lang.t("आवेदन भेजें?", "Send application?"))
        .setMessage(
          Lang.t("इस नौकरी में 1 आवेदन लगेगा, ${balance - 1} बचेंगे।", "This job uses 1 application, leaving ${balance - 1}.") +
            "\n\n" + ApplicationPackCopy.noGuarantee(),
        )
        .setPositiveButton(Lang.t("हाँ, भेजें", "Yes, send")) { _, _ -> send(name, phone, email) }
        .setNegativeButton(Lang.t("अभी नहीं", "Not now"), null)
        .show()
    } else {
      send(name, phone, email)
    }
  }

  private fun send(name: String, phone: String, email: String) {
    binding.submitButton.isEnabled = false
    binding.submitButton.text = Lang.t("भेज रहे हैं…", "Sending…")

    viewModel.submitApplication(
      videoId = videoId.takeIf { it > 0 },
      scheduledImageId = scheduledImageId.takeIf { it > 0 },
      jobTitle = JobTitleCopy.forRequest(jobTitle),
      name = name,
      phone = phone,
      email = email,
      resumeUri = selectedResumeUri,
    )
  }

  private fun observeViewModel() {
    viewModel.packInfo.observe(this) { showPackHint(it) }

    viewModel.existingApplication.observe(this) { application ->
      existingApplication = application
      showPackHint(viewModel.packInfo.value)
      showExistingApplication(application)
    }

    viewModel.checkingExisting.observe(this) { checking ->
      binding.existingCheckProgress.visibility =
        if (checking && existingApplication == null) View.VISIBLE else View.GONE
    }

    viewModel.submitResult.observe(this) { success ->
      binding.submitButton.isEnabled = true
      binding.submitButton.text = Lang.t("आवेदन भेजें", "Send application")

      if (success) {
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.JOB_STATUS_UPDATE_PENDING, true))

        val applicationId = viewModel.applicationId.value?.toIntOrNull()
        if (viewModel.requiresPayment.value == true) {
          openPayment(applicationId)
        } else if (viewModel.applicationsLeft != null) {
          startActivity(ApplySuccessActivity.intent(this, applicationId ?: 0, jobTitle, viewModel.applicationsLeft))
        } else {
          openStatus(applicationId)
        }
        finish()
      } else {
        Toast.makeText(
          this,
          viewModel.errorMessage.value ?: Lang.t("आवेदन नहीं गया, फिर कोशिश करें", "Application not sent, try again"),
          Toast.LENGTH_LONG,
        ).show()
      }
    }

    viewModel.isLoading.observe(this) { loading ->
      binding.submitButton.isEnabled = !loading
      binding.submitButton.text = if (loading) Lang.t("भेज रहे हैं…", "Sending…") else Lang.t("आवेदन भेजें", "Send application")
    }
  }

  private fun showExistingApplication(application: JobApplicationDto?) {
    if (application == null) {
      binding.alreadyAppliedPanel.visibility = View.GONE
      binding.applyFormFields.visibility = View.VISIBLE
      return
    }

    binding.applyFormFields.visibility = View.GONE
    binding.alreadyAppliedPanel.visibility = View.VISIBLE
    binding.jobTitle.text = JobTitleCopy.display(application.jobTitle ?: jobTitle)
    binding.alreadyAppliedTitle.text = ApplicationPaymentCopy.alreadyAppliedTitle()
    binding.alreadyAppliedPayment.text = ApplicationPaymentCopy.applyPaymentDetail(
      application.paymentStatus,
      application.amountPaise,
      application.fromPack == true,
    )
    binding.payNowButton.visibility =
      if (ApplicationPaymentCopy.needsPayment(application.paymentStatus, application.amountPaise)) {
        View.VISIBLE
      } else {
        View.GONE
      }
  }

  private fun openStatus(applicationId: Int?) {
    if (applicationId == null || applicationId <= 0) return
    startActivity(
      Intent(this, ApplicationStatusActivity::class.java).apply {
        putExtra("application_id", applicationId.toString())
      },
    )
  }

  private fun openPayment(applicationId: Int?) {
    if (applicationId == null || applicationId <= 0) return
    startActivity(
      Intent(this, PaymentActivity::class.java).apply {
        putExtra(PaymentActivity.EXTRA_APPLICATION_ID, applicationId.toString())
        putExtra(PaymentActivity.EXTRA_JOB_TITLE, existingApplication?.jobTitle ?: jobTitle)
      },
    )
  }

  private fun getFileNameFromUri(uri: Uri): String? {
    val cursor = contentResolver.query(uri, null, null, null, null)
    return cursor?.use {
      val nameIndex = it.getColumnIndex(android.provider.MediaStore.MediaColumns.DISPLAY_NAME)
      it.moveToFirst()
      it.getString(nameIndex)
    }
  }
}
