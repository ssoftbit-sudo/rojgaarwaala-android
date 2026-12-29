package com.srijeesolution.rojgaarwaala.presentation.adaptor

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import android.view.View
import com.srijeesolution.rojgaarwaala.data.remote.model.JobApplicationDto
import com.srijeesolution.rojgaarwaala.databinding.ItemAppliedJobBinding
import com.srijeesolution.rojgaarwaala.utils.ApplicationPaymentCopy
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy

class AppliedJobsAdapter(
    private var applications: List<JobApplicationDto>,
    private val onItemClick: (JobApplicationDto) -> Unit,
) : RecyclerView.Adapter<AppliedJobsAdapter.AppliedJobViewHolder>() {

    fun updateApplications(newApplications: List<JobApplicationDto>) {
        applications = newApplications
        notifyDataSetChanged()
    }

    inner class AppliedJobViewHolder(
        private val binding: ItemAppliedJobBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(application: JobApplicationDto, position: Int) {
            binding.appliedJobIndex.text = (position + 1).toString()
            binding.appliedJobTitle.text = JobTitleCopy.display(application.jobTitle)
            binding.appliedJobMeta.text = buildString {
                application.categoryName?.takeIf { it.isNotBlank() }?.let { append(it) }
                application.appliedAt?.takeIf { it.isNotBlank() }?.let {
                    if (isNotEmpty()) append(" • ")
                    append(Lang.t("आवेदन $it", "Applied $it"))
                }
            }.ifBlank { formatStatus(application.status) }

            val badge = ApplicationPaymentCopy.listBadge(
                application.paymentStatus,
                application.amountPaise,
                application.fromPack == true,
                application.packReturned == true,
            )
            if (badge.isNullOrBlank()) {
                binding.appliedJobPaymentBadge.visibility = View.GONE
            } else {
                binding.appliedJobPaymentBadge.visibility = View.VISIBLE
                binding.appliedJobPaymentBadge.text = badge
                // Royal pill colour: green when paid, red when failed, gold when pending.
                val color = when {
                    badge.contains("फ़ेल") || badge.contains("फेल") || badge.contains("fail", true) -> 0xFFC0392B.toInt()
                    badge.contains("बाक") || badge.contains("pending", true) -> 0xFF8A5A00.toInt()
                    else -> 0xFF0F4D3A.toInt()
                }
                binding.appliedJobPaymentBadge.setTextColor(color)
                binding.appliedJobPaymentBadge.backgroundTintList = android.content.res.ColorStateList.valueOf(
                    android.graphics.Color.argb(36, android.graphics.Color.red(color), android.graphics.Color.green(color), android.graphics.Color.blue(color)))
            }

            binding.root.setOnClickListener {
                onItemClick(application)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppliedJobViewHolder {
        val binding = ItemAppliedJobBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return AppliedJobViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AppliedJobViewHolder, position: Int) {
        holder.bind(applications[position], position)
    }

    override fun getItemCount(): Int = applications.size

    private fun formatStatus(status: String?): String {
        return status?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Applied"
    }
}
