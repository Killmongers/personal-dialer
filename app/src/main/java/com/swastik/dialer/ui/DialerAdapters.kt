package com.swastik.dialer.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.swastik.dialer.R
import com.swastik.dialer.core.ContactMatchCandidate
import com.swastik.dialer.core.PhoneFormatter
import com.swastik.dialer.data.RecentCallEntry
import com.swastik.dialer.data.RecentCallType
import com.swastik.dialer.databinding.ItemContactRowBinding
import com.swastik.dialer.databinding.ItemFavoriteTileBinding
import com.swastik.dialer.databinding.ItemRecentCallBinding
import com.swastik.dialer.databinding.ItemT9SuggestionBinding

class FavoritesAdapter(
    private val onCall: (ContactMatchCandidate) -> Unit,
    private val onLongClick: (ContactMatchCandidate) -> Unit,
) : ListAdapter<ContactMatchCandidate, FavoritesAdapter.Holder>(ContactDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemFavoriteTileBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemFavoriteTileBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ContactMatchCandidate) {
            binding.tvFavName.text = item.name.substringBefore(" ")
            binding.tvFavSub.text = item.typeLabel
            AvatarBinder.bind(
                binding.tvFavInitials,
                binding.ivFavPhoto,
                item.name,
                item.phoneNumber,
                item.photoUri,
            )
            binding.root.setOnClickListener { onCall(item) }
            binding.root.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }
    }
}

class RecentsAdapter(
    private val onCall: (RecentCallEntry) -> Unit,
    private val onOpenOptions: (RecentCallEntry) -> Unit,
) : ListAdapter<RecentCallEntry, RecentsAdapter.Holder>(RecentDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemRecentCallBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemRecentCallBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: RecentCallEntry) {
            val ctx = binding.root.context
            binding.tvRecentTitle.text = item.displayName

            val titleColor = if (item.type == RecentCallType.MISSED) {
                ContextCompat.getColor(ctx, R.color.call_missed_red)
            } else {
                ContextCompat.getColor(ctx, R.color.dialer_on_surface)
            }
            binding.tvRecentTitle.setTextColor(titleColor)

            val (iconRes, iconColorRes, typeText) = when (item.type) {
                RecentCallType.INCOMING -> Triple(
                    R.drawable.ic_call_received,
                    R.color.call_incoming_blue,
                    "Incoming",
                )
                RecentCallType.OUTGOING -> Triple(
                    R.drawable.ic_call_made,
                    R.color.call_outgoing_green,
                    "Outgoing",
                )
                RecentCallType.MISSED -> Triple(
                    R.drawable.ic_call_missed,
                    R.color.call_missed_red,
                    "Missed",
                )
                RecentCallType.REJECTED -> Triple(
                    R.drawable.ic_call_missed,
                    R.color.dialer_on_surface_variant,
                    "Declined",
                )
            }

            binding.ivCallDirection.setImageResource(iconRes)
            binding.ivCallDirection.setColorFilter(ContextCompat.getColor(ctx, iconColorRes))

            val metaParts = ArrayList<String>()
            metaParts.add(typeText)
            if (!item.simSlotLabel.isNullOrBlank()) {
                metaParts.add(item.simSlotLabel)
            }
            metaParts.add(PhoneFormatter.formatRelativeCallTime(item.timestampMs))
            if (item.durationSec > 0L) {
                metaParts.add(PhoneFormatter.formatElapsedTimer(item.durationSec))
            }
            binding.tvRecentMeta.text = metaParts.joinToString(" • ")

            AvatarBinder.bind(
                binding.tvRecentInitials,
                binding.ivRecentPhoto,
                item.displayName,
                item.number,
                item.photoUri,
            )

            binding.btnRecentCall.setOnClickListener { onCall(item) }
            binding.root.setOnClickListener { onOpenOptions(item) }
        }
    }

    private object RecentDiff : DiffUtil.ItemCallback<RecentCallEntry>() {
        override fun areItemsTheSame(oldItem: RecentCallEntry, newItem: RecentCallEntry): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: RecentCallEntry, newItem: RecentCallEntry): Boolean =
            oldItem == newItem
    }
}

class ContactsAdapter(
    private val onCall: (ContactMatchCandidate) -> Unit,
    private val onToggleFavorite: (ContactMatchCandidate) -> Unit,
    private val onOpenOptions: (ContactMatchCandidate) -> Unit,
) : ListAdapter<ContactMatchCandidate, ContactsAdapter.Holder>(ContactDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemContactRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemContactRowBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ContactMatchCandidate) {
            val ctx = binding.root.context
            binding.tvContactName.text = item.name
            binding.tvContactSub.text = "${item.phoneNumber} • ${item.typeLabel}"
            binding.btnContactStar.setImageResource(
                if (item.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
            )
            binding.btnContactStar.setColorFilter(
                ContextCompat.getColor(
                    ctx,
                    if (item.isFavorite) R.color.dialer_primary else R.color.dialer_on_surface_variant,
                ),
            )

            AvatarBinder.bind(
                binding.tvContactInitials,
                binding.ivContactPhoto,
                item.name,
                item.phoneNumber,
                item.photoUri,
            )

            binding.btnContactCall.setOnClickListener { onCall(item) }
            binding.btnContactStar.setOnClickListener { onToggleFavorite(item) }
            binding.root.setOnClickListener { onOpenOptions(item) }
        }
    }
}

class T9SuggestionsAdapter(
    private val onSelect: (ContactMatchCandidate) -> Unit,
    private val onCall: (ContactMatchCandidate) -> Unit,
) : ListAdapter<ContactMatchCandidate, T9SuggestionsAdapter.Holder>(ContactDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemT9SuggestionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemT9SuggestionBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ContactMatchCandidate) {
            binding.tvT9Name.text = item.name
            binding.tvT9Number.text = "${item.phoneNumber} • ${item.typeLabel}"
            binding.tvT9Initials.text = PhoneFormatter.extractInitials(item.name, item.phoneNumber)
            binding.root.setOnClickListener { onSelect(item) }
            binding.btnT9Call.setOnClickListener { onCall(item) }
        }
    }
}

private object ContactDiff : DiffUtil.ItemCallback<ContactMatchCandidate>() {
    override fun areItemsTheSame(
        oldItem: ContactMatchCandidate,
        newItem: ContactMatchCandidate,
    ): Boolean = oldItem.id == newItem.id && oldItem.phoneNumber == newItem.phoneNumber

    override fun areContentsTheSame(
        oldItem: ContactMatchCandidate,
        newItem: ContactMatchCandidate,
    ): Boolean = oldItem == newItem
}
