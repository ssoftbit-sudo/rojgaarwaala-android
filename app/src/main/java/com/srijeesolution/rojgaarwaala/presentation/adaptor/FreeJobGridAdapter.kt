package com.srijeesolution.rojgaarwaala.presentation.adaptor

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.FreeJobFeed
import com.srijeesolution.rojgaarwaala.utils.FreeJobItem
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy

/** Royal 8l tile view: two jobs per row. Only shows jobs; opening and applying stay with the caller. */
class FreeJobGridAdapter(
    private val onClick: (FreeJobItem) -> Unit,
) : RecyclerView.Adapter<FreeJobGridAdapter.Holder>() {

    private val items = mutableListOf<FreeJobItem>()

    fun submit(newItems: List<FreeJobItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_free_job_grid, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val job = item.job
        val url = job.imageUrl.orEmpty()
        if (url.isNotBlank()) {
            Glide.with(holder.image).load(url).placeholder(R.drawable.no_image_placeholder)
                .error(R.drawable.no_image_placeholder).centerCrop().dontAnimate().into(holder.image)
        } else {
            holder.image.setImageResource(R.drawable.no_image_placeholder)
        }
        holder.isNew.visibility = if (FreeJobFeed.isFresh(job)) View.VISIBLE else View.GONE
        holder.title.text = JobTitleCopy.display(job.title, holder.itemView.context.getString(R.string.free_job))
        val salary = FreeJobFeed.salaryLine(job)
        holder.salary.text = salary
        holder.salary.visibility = if (salary.isBlank()) View.GONE else View.VISIBLE
        holder.place.text = FreeJobFeed.placeWithDistance(job)
        holder.card.setOnClickListener { onClick(item) }
    }

    override fun getItemCount() = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val card: View = view.findViewById(R.id.fjgCard)
        val image: ImageView = view.findViewById(R.id.fjgImage)
        val isNew: View = view.findViewById(R.id.fjgNew)
        val title: TextView = view.findViewById(R.id.fjgTitle)
        val salary: TextView = view.findViewById(R.id.fjgSalary)
        val place: TextView = view.findViewById(R.id.fjgPlace)
    }
}
