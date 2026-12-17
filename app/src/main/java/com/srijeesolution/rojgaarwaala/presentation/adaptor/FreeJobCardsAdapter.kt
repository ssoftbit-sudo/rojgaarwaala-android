package com.srijeesolution.rojgaarwaala.presentation.adaptor

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.bumptech.glide.Glide
import androidx.recyclerview.widget.RecyclerView
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.FreeJobFeed
import com.srijeesolution.rojgaarwaala.utils.FreeJobItem
import com.srijeesolution.rojgaarwaala.utils.JobMapPins
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy
import com.srijeesolution.rojgaarwaala.utils.TimeUtils

class FreeJobCardsAdapter(
    private val onClick: (FreeJobItem) -> Unit,
    private val onApply: (FreeJobItem) -> Unit = onClick,
    private val onCall: (FreeJobItem) -> Unit = {},
) : RecyclerView.Adapter<FreeJobCardsAdapter.Holder>() {

    private val items = mutableListOf<FreeJobItem>()

    fun submit(newItems: List<FreeJobItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_free_job_card, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val job = item.job
        val category = item.categoryTitle?.trim().orEmpty()
        val company = category.ifBlank { FreeJobFeed.companyName(item) }
        holder.avatar.text = company.firstOrNull()?.uppercaseChar()?.toString() ?: "R"
        val icon = item.categoryIcon?.takeIf { it.isNotBlank() }
        holder.avatarIcon.visibility = if (icon != null) View.VISIBLE else View.GONE
        if (icon != null) {
            Glide.with(holder.avatarIcon).load(icon).circleCrop().into(holder.avatarIcon)
        } else {
            Glide.with(holder.avatarIcon).clear(holder.avatarIcon)
        }
        holder.company.text = company
        holder.title.text = JobTitleCopy.display(job.title, holder.itemView.context.getString(R.string.free_job))
        holder.meta.text = FreeJobFeed.shortAgo(job)
        holder.isNew.visibility = if (FreeJobFeed.isFresh(job)) View.VISIBLE else View.GONE
        val salary = FreeJobFeed.salaryLine(job)
        holder.salary.text = salary
        holder.salary.visibility = if (salary.isBlank()) View.GONE else View.VISIBLE
        val place = FreeJobFeed.placeWithDistance(job)
        holder.place.text = place
        holder.place.visibility = if (place.isBlank()) View.GONE else View.VISIBLE
        holder.call.visibility = if (job.phoneNumber.isNullOrBlank()) View.GONE else View.VISIBLE
        holder.itemView.setOnClickListener { onClick(item) }
        holder.apply.setOnClickListener { onApply(item) }
        holder.call.setOnClickListener { onCall(item) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val avatar: TextView = view.findViewById(R.id.freeJobAvatar)
        val avatarIcon: ImageView = view.findViewById(R.id.freeJobAvatarIcon)
        val company: TextView = view.findViewById(R.id.freeJobCompany)
        val isNew: View = view.findViewById(R.id.freeJobNew)
        val title: TextView = view.findViewById(R.id.freeJobTitle)
        val meta: TextView = view.findViewById(R.id.freeJobMeta)
        val salary: TextView = view.findViewById(R.id.freeJobSalary)
        val place: TextView = view.findViewById(R.id.freeJobPlace)
        val apply: View = view.findViewById(R.id.freeJobApply)
        val call: View = view.findViewById(R.id.freeJobCall)
    }
}
