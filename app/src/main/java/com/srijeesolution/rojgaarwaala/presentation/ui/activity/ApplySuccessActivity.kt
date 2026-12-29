package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.srijeesolution.rojgaarwaala.databinding.ActivityApplySuccessBinding
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy
import com.srijeesolution.rojgaarwaala.utils.Lang
import dagger.hilt.android.AndroidEntryPoint

/** The application went in (or a pack was added), and how many applications are left. */
@AndroidEntryPoint
class ApplySuccessActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityApplySuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val applicationId = intent.getIntExtra(EXTRA_ID, 0)
        val left = intent.getIntExtra(EXTRA_LEFT, -1)
        val applied = applicationId > 0
        val title = intent.getStringExtra(EXTRA_TITLE)

        binding.successTitle.text = if (applied) Lang.t("आवेदन हो गया", "Application sent") else Lang.t("पैक जुड़ गया", "Pack added")
        binding.successJob.text = JobTitleCopy.display(title)
        binding.successJob.visibility = if (applied && !title.isNullOrBlank()) View.VISIBLE else View.GONE
        binding.successLeftCard.visibility = if (left >= 0) View.VISIBLE else View.GONE
        binding.successLeft.text = ApplicationPackCopy.left(left)
        binding.successLeftNote.text = when {
            left > 0 && applied -> Lang.t("दूसरी नौकरी में लगाएँ, अब पैसे नहीं लगेंगे।", "Use them on other jobs, nothing more to pay.")
            left > 0 -> Lang.t("नौकरी चुनें और आवेदन करें।", "Choose a job and apply.")
            else -> Lang.t("अगली नौकरी के लिए नया पैक लेना होगा।", "You need a new pack for the next job.")
        }
        binding.successMore.text = if (applied) Lang.t("दूसरी नौकरी देखें", "See another job") else Lang.t("नौकरी देखें", "See jobs")
        binding.successMore.setOnClickListener { openReels() }
        binding.successMine.text = if (applied) Lang.t("आवेदन का हाल देखें", "See application status") else Lang.t("मेरे आवेदन", "My applications")
        binding.successMine.setOnClickListener {
            startActivity(
                if (applied) Intent(this, ApplicationStatusActivity::class.java).putExtra("application_id", applicationId.toString())
                else Intent(this, AppliedJobsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            finish()
        }
    }

    private fun openReels() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_REELS, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    companion object {
        private const val EXTRA_ID = "application_id"
        private const val EXTRA_TITLE = "job_title"
        private const val EXTRA_LEFT = "left"

        /** [applicationId] 0 means only a pack was bought; [left] null hides the count. */
        fun intent(context: Context, applicationId: Int, title: String?, left: Int?): Intent =
            Intent(context, ApplySuccessActivity::class.java)
                .putExtra(EXTRA_ID, applicationId).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_LEFT, left ?: -1)
    }
}
