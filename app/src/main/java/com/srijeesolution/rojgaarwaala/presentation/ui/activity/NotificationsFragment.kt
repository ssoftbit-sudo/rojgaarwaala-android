package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.InAppNotification
import com.srijeesolution.rojgaarwaala.utils.InAppNotificationStore
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Notifications tab in the bottom bar. Opening it marks everything read. */
@AndroidEntryPoint
class NotificationsFragment : Fragment() {

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.activity_notifications, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // The bar already shows where the user is; no back arrow on a tab.
        view.findViewById<View>(R.id.backButton).visibility = View.GONE
        // The main header already says "सूचनाएँ".
        (view.findViewById<View>(R.id.screenTitle).parent as? View)?.visibility = View.GONE

        val items = InAppNotificationStore.list(sharedPrefs)
        InAppNotificationStore.markAllRead(sharedPrefs)
        (activity as? MainActivity)?.refreshNotificationUi()

        val empty = view.findViewById<TextView>(R.id.emptyStateText)
        val list = view.findViewById<RecyclerView>(R.id.notificationsRecyclerView)
        if (items.isEmpty()) {
            empty.visibility = View.VISIBLE
            list.visibility = View.GONE
        } else {
            empty.visibility = View.GONE
            list.visibility = View.VISIBLE
            list.layoutManager = LinearLayoutManager(requireContext())
            list.adapter = NotificationsAdapter(items) { open(it) }
        }
    }

    private fun open(item: InAppNotification) {
        if (item.type.isBlank()) return
        startActivity(
            Intent(requireContext(), MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("type", item.type)
                putExtra("notification_type", item.type)
                putExtra("id", item.targetId)
                putExtra("notification_id", item.targetId)
                putExtra("scheduled_image_id", item.targetId)
                putExtra("application_id", item.targetId)
                putExtra("video_id", item.targetId)
                putExtra("from_inbox", true)
            },
        )
    }
}
