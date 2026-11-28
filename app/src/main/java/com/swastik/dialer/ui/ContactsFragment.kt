package com.swastik.dialer.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.swastik.dialer.R
import com.swastik.dialer.core.ContactMatchCandidate
import com.swastik.dialer.databinding.FragmentContactsBinding

class ContactsFragment : Fragment() {

    private var _binding: FragmentContactsBinding? = null
    private val binding get() = _binding!!

    private val adapter by lazy {
        ContactsAdapter(
            onCall = { host()?.placeCallFromFragment(it.phoneNumber) },
            onToggleFavorite = { contact -> host()?.toggleFavoriteFromFragment(contact) },
            onOpenOptions = { host()?.showActionsFromFragment(it.name, it.phoneNumber, it.id, null) },
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = FragmentContactsBinding.inflate(inflater, container, false)
        binding.rvTab.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTab.adapter = adapter
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.rowCreateContact.setOnClickListener {
            host()?.openCreateContactFromFragment("")
        }
        host()?.syncFragment(this)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun submitList(
        contacts: List<ContactMatchCandidate>,
        missingPermissions: Boolean = false,
    ) {
        if (_binding == null) return
        adapter.submitList(contacts)
        if (contacts.isEmpty()) {
            binding.tvTabEmpty.text = if (missingPermissions) {
                "Allow Contacts permission to view your contacts."
            } else {
                getString(R.string.empty_contacts)
            }
            binding.tvTabEmpty.visibility = View.VISIBLE
        } else {
            binding.tvTabEmpty.visibility = View.GONE
        }
    }

    private fun host() = activity as? MainActivity

    companion object {
        fun newInstance() = ContactsFragment()
    }
}
