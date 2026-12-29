package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.JobApplicationDto
import com.srijeesolution.rojgaarwaala.databinding.ActivityAppliedJobsBinding
import com.srijeesolution.rojgaarwaala.presentation.adaptor.AppliedJobsAdapter
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.JobApplicationsViewModel
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.utils.ApplicationPaymentCopy
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class AppliedJobsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppliedJobsBinding
    private val viewModel: JobApplicationsViewModel by viewModels()
    private lateinit var adapter: AppliedJobsAdapter
    private var allApplications: List<JobApplicationDto> = emptyList()
    private var paidOnlyLaunch = false
    private var showPaidOnly = false

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppliedJobsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (!sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            Toast.makeText(this, Lang.t("नौकरी का हाल देखने के लिए लॉगिन करें", "Log in to see job status"), Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        paidOnlyLaunch = intent.getBooleanExtra(EXTRA_PAID_ONLY, false)
        showPaidOnly = paidOnlyLaunch
        binding.screenTitle.text = if (paidOnlyLaunch) Lang.t("पैसे दिए आवेदन", "Paid applications") else Lang.t("मेरे आवेदन का हाल", "Applied job status")
        binding.filterChips.visibility = if (paidOnlyLaunch) View.GONE else View.VISIBLE
        updateChipStyles()

        adapter = AppliedJobsAdapter(emptyList()) { application ->
            val intent = Intent(this, ApplicationStatusActivity::class.java)
            intent.putExtra("application_id", application.id?.toString().orEmpty())
            startActivity(intent)
        }

        binding.appliedJobsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.appliedJobsRecyclerView.adapter = adapter

        binding.backButton.setOnClickListener { finish() }
        binding.chipAll.setOnClickListener {
            showPaidOnly = false
            updateChipStyles()
            renderList()
        }
        binding.chipPaid.setOnClickListener {
            showPaidOnly = true
            updateChipStyles()
            renderList()
        }

        viewModel.applications.observe(this) { applications ->
            allApplications = applications
            renderList()
        }

        binding.packMore.text = Lang.t("और पैक लें", "Get a pack")
        binding.packMore.setOnClickListener {
            startActivity(Intent(this, PaymentActivity::class.java).putExtra(PaymentActivity.EXTRA_PACK_ONLY, true))
        }
        viewModel.packInfo.observe(this) { info ->
            val balance = info?.balance ?: 0
            binding.packCard.visibility = if (info != null && (balance > 0 || !info.packs.isNullOrEmpty())) View.VISIBLE else View.GONE
            binding.packLeft.text = ApplicationPackCopy.left(balance)
            val history = info?.history.orEmpty()
            binding.packEnds.text = listOfNotNull(
                info?.endsAt?.takeIf { balance > 0 }?.let { Lang.t("$it तक लगाएँ", "Use by $it") },
                Lang.t("हिसाब देखें ›", "See history ›").takeIf { history.isNotEmpty() },
            ).joinToString(" · ")
            binding.packEnds.visibility = if (binding.packEnds.text.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.packInfoBox.setOnClickListener(if (history.isEmpty()) null else View.OnClickListener {
                AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
                    .setTitle(Lang.t("पैक का हिसाब", "Pack history"))
                    .setMessage(history.joinToString("\n\n") { ApplicationPackCopy.move(it) })
                    .setPositiveButton(Lang.t("ठीक है", "OK"), null)
                    .show()
            })
        }

        viewModel.isLoading.observe(this) { loading ->
            binding.loadingProgress.visibility = if (loading) View.VISIBLE else View.GONE
        }

        viewModel.errorMessage.observe(this) { message ->
            message?.let {
                Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
            }
        }

        viewModel.markJobStatusSeen()
    }

    override fun onResume() {
        super.onResume()
        if (sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            viewModel.refreshApplications(isLoggedIn = true)
            viewModel.loadPacks()
        }
    }

    private fun renderList() {
        val visible = if (showPaidOnly) {
            allApplications.filter {
                ApplicationPaymentCopy.isFeePaid(it.paymentStatus, it.amountPaise)
            }
        } else {
            allApplications
        }
        adapter.updateApplications(visible)
        binding.emptyStateText.text = if (showPaidOnly) {
            Lang.t("अभी कोई पैसे दिया आवेदन नहीं।", "No paid applications yet.")
        } else {
            Lang.t("अभी कोई आवेदन नहीं। काम देखें और आवेदन करें।", "No applications yet. Find a job and apply.")
        }
        binding.emptyStateText.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        binding.appliedJobsRecyclerView.visibility = if (visible.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateChipStyles() {
        // Royal 8f ⑥: selected tab is the green pill, the other plain text.
        listOf(binding.chipAll to !showPaidOnly, binding.chipPaid to showPaidOnly).forEach { (chip, on) ->
            if (on) chip.setBackgroundResource(R.drawable.bg_royal_button_green) else chip.background = null
            chip.setTextColor(if (on) android.graphics.Color.WHITE else getColor(R.color.text_secondary))
        }
    }

    companion object {
        const val EXTRA_PAID_ONLY = "paid_only"
    }
}
