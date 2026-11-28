package com.swastik.dialer.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.swastik.dialer.R
import com.swastik.dialer.data.RecentCallEntry
import com.swastik.dialer.data.RecentCallType
import com.swastik.dialer.databinding.FragmentRecentsBinding

class RecentsFragment : Fragment() {

    private var _binding: FragmentRecentsBinding? = null
    private val binding get() = _binding!!

    private val adapter by lazy {
        RecentsAdapter(
            onCall = { host()?.placeCallFromFragment(it.number) },
            onOpenOptions = { host()?.showActionsFromFragment(it.displayName, it.number, null, it.id) },
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = FragmentRecentsBinding.inflate(inflater, container, false)
        binding.rvTab.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTab.adapter = adapter
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.chipAllCalls.setOnClickListener {
            host()?.setMissedFilterFromFragment(false)
        }
        binding.chipMissedCalls.setOnClickListener {
            host()?.setMissedFilterFromFragment(true)
        }
        host()?.syncFragment(this)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun submitList(
        entries: List<RecentCallEntry>,
        missedOnly: Boolean,
        missingPermissions: Boolean = false,
    ) {
        if (_binding == null) return
        binding.chipAllCalls.isChecked = !missedOnly
        binding.chipMissedCalls.isChecked = missedOnly

        val list = if (missedOnly) entries.filter { it.type == RecentCallType.MISSED } else entries
        adapter.submitList(list)
        if (list.isEmpty()) {
            binding.tvTabEmpty.text = when {
                missingPermissions -> "Grant Phone & Call Log permissions to display call history."
                missedOnly -> getString(R.string.empty_missed)
                else -> getString(R.string.empty_recents)
            }
            binding.tvTabEmpty.visibility = View.VISIBLE
        } else {
            binding.tvTabEmpty.visibility = View.GONE
        }
    }

    private fun host() = activity as? MainActivity

    companion object {
        fun newInstance() = RecentsFragment()
    }
}
