package com.swastik.dialer.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import com.swastik.dialer.R
import com.swastik.dialer.core.ContactMatchCandidate
import com.swastik.dialer.core.DialerUiLogic
import com.swastik.dialer.core.RecentSearchCandidate
import com.swastik.dialer.data.RecentCallEntry
import com.swastik.dialer.databinding.FragmentTabBinding

class FavoritesFragment : Fragment() {

    private var _binding: FragmentTabBinding? = null
    private val binding get() = _binding!!

    private val adapter by lazy {
        FavoritesAdapter(
            onCall = { host()?.placeCallFromFragment(it.phoneNumber) },
            onLongClick = { host()?.showActionsFromFragment(it.name, it.phoneNumber, it.id, null) },
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = FragmentTabBinding.inflate(inflater, container, false)
        binding.rvTab.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.rvTab.adapter = adapter
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        host()?.syncFragment(this)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun submitList(
        contacts: List<ContactMatchCandidate>,
        recents: List<RecentCallEntry>,
    ) {
        if (_binding == null) return
        val recentCandidates = recents.map {
            RecentSearchCandidate(it.id, it.number, it.displayName, it.photoUri)
        }
        val list = DialerUiLogic.selectFavoritesOrFrequents(contacts, recentCandidates)
        adapter.submitList(list)
        if (list.isEmpty()) {
            binding.tvTabEmpty.text = getString(R.string.empty_favorites)
            binding.tvTabEmpty.visibility = View.VISIBLE
        } else {
            binding.tvTabEmpty.visibility = View.GONE
        }
    }

    private fun host() = activity as? MainActivity

    companion object {
        fun newInstance() = FavoritesFragment()
    }
}
