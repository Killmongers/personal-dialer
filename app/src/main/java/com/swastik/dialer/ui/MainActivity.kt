package com.swastik.dialer.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.swastik.dialer.R
import com.swastik.dialer.core.CallPhase
import com.swastik.dialer.core.ContactMatchCandidate
import com.swastik.dialer.core.DialerUiLogic
import com.swastik.dialer.core.PhoneFormatter
import com.swastik.dialer.core.RecentSearchCandidate
import com.swastik.dialer.core.T9DialMatcher
import com.swastik.dialer.data.CallingAccountInfo
import com.swastik.dialer.data.DialerRepository
import com.swastik.dialer.data.RecentCallEntry
import com.swastik.dialer.databinding.ActivityMainBinding
import com.swastik.dialer.databinding.BottomSheetCallerActionsBinding
import com.swastik.dialer.telecom.DialerPreferences
import com.swastik.dialer.telecom.PersonalCallController
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: DialerRepository
    private lateinit var prefs: DialerPreferences

    private var missedFilterOnly = false
    private var allContacts: List<ContactMatchCandidate> = emptyList()
    private var allRecents: List<RecentCallEntry> = emptyList()
    private var callingAccounts: List<CallingAccountInfo> = emptyList()
    private var selectedAccountIndex: Int? = null
    private var dtmfToneGen: ToneGenerator? = null
    private var autoPromptedDefaults = false
    private var isSearchActive = false

    private fun favoritesFragment(): FavoritesFragment? =
        supportFragmentManager.findFragmentByTag("f$TAB_FAVORITES") as? FavoritesFragment

    private fun recentsFragment(): RecentsFragment? =
        supportFragmentManager.findFragmentByTag("f$TAB_RECENTS") as? RecentsFragment

    private fun contactsFragment(): ContactsFragment? =
        supportFragmentManager.findFragmentByTag("f$TAB_CONTACTS") as? ContactsFragment

    private val searchResultsAdapter = ContactsAdapter(
        onCall = { placeCallWithSelectedSim(it.phoneNumber) },
        onToggleFavorite = { contact -> toggleFavoriteFromFragment(contact) },
        onOpenOptions = {
            showCallerActionsSheet(
                name = it.name,
                number = it.phoneNumber,
                contactId = if (it.id > 0L) it.id else null,
                recentId = null,
            )
        },
    )

    private val t9Adapter = T9SuggestionsAdapter(
        onSelect = { contact ->
            binding.dialpadView.tvDialpadInput.text = contact.phoneNumber
            updateDialpadSuggestions()
        },
        onCall = { contact ->
            closeDialpad()
            placeCallWithSelectedSim(contact.phoneNumber)
        },
    )

    private val permissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshSetupBanner()
            reloadDeviceData()
            if (!isDefaultDialer()) requestDefaultDialerRole()
        }

    private val roleDialerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshSetupBanner()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DialerRepository(this)
        prefs = DialerPreferences(this)

        setupViewPager()
        setupNavigation()
        setupSearch()
        setupDialpad()
        setupActiveCallBanner()
        observeOngoingCall()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        binding.dialpadOverlay.visibility == View.VISIBLE -> closeDialpad()
                        isSearchActive -> exitSearch()
                        else -> {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            },
        )

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        callingAccounts = repository.loadCallingAccounts()
        updateSimBadge()
        refreshSetupBanner()
        reloadDeviceData()
        if (!autoPromptedDefaults) {
            autoPromptedDefaults = true
            promptPermissionsIfMissing()
        }
    }

    override fun onDestroy() {
        dtmfToneGen?.release()
        dtmfToneGen = null
        super.onDestroy()
    }

    private fun setupViewPager() {
        binding.viewPager.adapter = DialerPagerAdapter(this)
        binding.viewPager.offscreenPageLimit = 2

        binding.viewPager.registerOnPageChangeCallback(
            object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val navId = when (position) {
                        TAB_FAVORITES -> R.id.nav_favorites
                        TAB_CONTACTS -> R.id.nav_contacts
                        else -> R.id.nav_recents
                    }
                    if (binding.bottomNav.selectedItemId != navId) {
                        binding.bottomNav.selectedItemId = navId
                    }
                    pushDataToPosition(position)
                }
            },
        )

        binding.viewPager.setCurrentItem(TAB_RECENTS, false)
    }

    private fun setupNavigation() {
        binding.bottomNav.selectedItemId = R.id.nav_recents
        binding.bottomNav.setOnItemSelectedListener { item ->
            val page = when (item.itemId) {
                R.id.nav_favorites -> TAB_FAVORITES
                R.id.nav_contacts -> TAB_CONTACTS
                else -> TAB_RECENTS
            }
            if (binding.viewPager.currentItem != page) {
                binding.viewPager.setCurrentItem(page, true)
            }
            true
        }

        binding.btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, DialerSettingsActivity::class.java))
        }
        binding.fabDialpad.setOnClickListener {
            openDialpad()
        }
    }

    private fun setupSearch() {
        binding.rvSearchResults.layoutManager = LinearLayoutManager(this)
        binding.rvSearchResults.adapter = searchResultsAdapter

        binding.etSearch.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) enterSearch()
        }
        binding.etSearch.setOnClickListener {
            enterSearch()
        }
        binding.etSearch.onImeBackPressed = {
            if (isSearchActive) exitSearch()
        }
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else {
                false
            }
        }

        binding.btnSearchLeading.setOnClickListener {
            if (isSearchActive) {
                exitSearch()
            } else {
                binding.etSearch.requestFocus()
                showKeyboard(binding.etSearch)
            }
        }

        binding.searchDimOverlay.setOnClickListener {
            exitSearch()
        }

        binding.etSearch.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val hasText = !s.isNullOrEmpty()
                    binding.btnClearSearch.visibility = if (hasText) View.VISIBLE else View.GONE
                    if (isSearchActive) {
                        runSearch(s?.toString().orEmpty())
                    }
                }
            },
        )

        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.setText("")
        }
    }

    private fun enterSearch() {
        if (isSearchActive) return
        isSearchActive = true

        binding.viewPager.isUserInputEnabled = false
        binding.btnSearchLeading.setImageResource(R.drawable.ic_arrow_back)
        binding.btnSearchLeading.contentDescription = "Exit search"
        binding.btnOpenSettings.visibility = View.GONE
        binding.cardSetupBanner.visibility = View.GONE
        binding.bottomNav.visibility = View.GONE
        binding.fabDialpad.hide()

        binding.searchDimOverlay.animate().cancel()
        binding.viewPager.animate().cancel()

        binding.searchDimOverlay.alpha = 0f
        binding.searchDimOverlay.visibility = View.VISIBLE
        binding.searchDimOverlay.animate()
            .alpha(1f)
            .setDuration(180)
            .start()

        binding.viewPager.animate()
            .alpha(0.25f)
            .setDuration(180)
            .start()

        runSearch(binding.etSearch.text?.toString().orEmpty())
    }

    private fun exitSearch() {
        if (!isSearchActive) return
        isSearchActive = false

        hideKeyboard()
        binding.etSearch.setText("")
        binding.etSearch.clearFocus()
        binding.mainContainer.requestFocus()

        binding.btnSearchLeading.setImageResource(R.drawable.ic_search)
        binding.btnSearchLeading.contentDescription = "Search"
        binding.btnClearSearch.visibility = View.GONE
        binding.btnOpenSettings.visibility = View.VISIBLE
        binding.rvSearchResults.visibility = View.GONE
        binding.tvSearchEmptyState.visibility = View.GONE

        binding.searchDimOverlay.animate().cancel()
        binding.viewPager.animate().cancel()

        binding.searchDimOverlay.animate()
            .alpha(0f)
            .setDuration(150)
            .withEndAction {
                if (!isSearchActive) {
                    binding.searchDimOverlay.visibility = View.GONE
                }
            }
            .start()

        binding.viewPager.animate()
            .alpha(1f)
            .setDuration(150)
            .start()

        binding.viewPager.isUserInputEnabled = binding.dialpadOverlay.visibility != View.VISIBLE
        binding.bottomNav.visibility = View.VISIBLE
        if (binding.dialpadOverlay.visibility != View.VISIBLE) {
            binding.fabDialpad.show()
        }
        refreshSetupBanner()
    }

    private fun runSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            searchResultsAdapter.submitList(emptyList())
            binding.rvSearchResults.visibility = View.GONE
            binding.tvSearchEmptyState.visibility = View.GONE
            return
        }

        val recentCandidates = allRecents.map {
            RecentSearchCandidate(it.id, it.number, it.displayName, it.photoUri)
        }
        val combined = DialerUiLogic.searchContactsAndRecents(q, allContacts, recentCandidates)
        searchResultsAdapter.submitList(combined)
        if (combined.isEmpty()) {
            binding.rvSearchResults.visibility = View.GONE
            binding.tvSearchEmptyState.text = "No matching contacts found"
            binding.tvSearchEmptyState.visibility = View.VISIBLE
        } else {
            binding.tvSearchEmptyState.visibility = View.GONE
            binding.rvSearchResults.visibility = View.VISIBLE
        }
    }

    private fun showKeyboard(view: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val token = currentFocus?.windowToken ?: binding.etSearch.windowToken
        imm.hideSoftInputFromWindow(token, 0)
    }

    private fun setupDialpad() {
        binding.rvT9Matches.layoutManager = LinearLayoutManager(this)
        binding.rvT9Matches.adapter = t9Adapter

        binding.dialpadOverlay.setOnClickListener { closeDialpad() }
        binding.dialpadView.btnHideDialpad.setOnClickListener { closeDialpad() }

        val keyMappings = listOf(
            binding.dialpadView.key1 to Pair('1', ToneGenerator.TONE_DTMF_1),
            binding.dialpadView.key2 to Pair('2', ToneGenerator.TONE_DTMF_2),
            binding.dialpadView.key3 to Pair('3', ToneGenerator.TONE_DTMF_3),
            binding.dialpadView.key4 to Pair('4', ToneGenerator.TONE_DTMF_4),
            binding.dialpadView.key5 to Pair('5', ToneGenerator.TONE_DTMF_5),
            binding.dialpadView.key6 to Pair('6', ToneGenerator.TONE_DTMF_6),
            binding.dialpadView.key7 to Pair('7', ToneGenerator.TONE_DTMF_7),
            binding.dialpadView.key8 to Pair('8', ToneGenerator.TONE_DTMF_8),
            binding.dialpadView.key9 to Pair('9', ToneGenerator.TONE_DTMF_9),
            binding.dialpadView.keyStar to Pair('*', ToneGenerator.TONE_DTMF_S),
            binding.dialpadView.key0 to Pair('0', ToneGenerator.TONE_DTMF_0),
            binding.dialpadView.keyPound to Pair('#', ToneGenerator.TONE_DTMF_P),
        )

        for ((view, mapping) in keyMappings) {
            view.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                playKeypadTone(mapping.second)
                appendDialDigit(mapping.first)
            }
        }

        binding.dialpadView.key0.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            appendDialDigit('+')
            true
        }

        binding.dialpadView.btnBackspace.setOnClickListener {
            val current = binding.dialpadView.tvDialpadInput.text?.toString().orEmpty()
            if (current.isNotEmpty()) {
                binding.dialpadView.tvDialpadInput.text = current.dropLast(1)
                updateDialpadSuggestions()
            }
        }
        binding.dialpadView.btnBackspace.setOnLongClickListener {
            binding.dialpadView.tvDialpadInput.text = ""
            updateDialpadSuggestions()
            true
        }

        binding.dialpadView.btnDialpadCreateContact.setOnClickListener {
            val number = binding.dialpadView.tvDialpadInput.text?.toString().orEmpty()
            if (number.isNotBlank()) openCreateContact(number)
        }

        binding.dialpadView.btnSimBadge.setOnClickListener { anchor -> showSimMenu(anchor) }

        binding.dialpadView.btnDialpadCall.setOnClickListener {
            val current = binding.dialpadView.tvDialpadInput.text?.toString().orEmpty()
            if (current.isBlank()) {
                val lastDialed = allRecents.firstOrNull { it.number.isNotBlank() }?.number.orEmpty()
                if (lastDialed.isNotBlank()) {
                    binding.dialpadView.tvDialpadInput.text = lastDialed
                    updateDialpadSuggestions()
                }
            } else {
                closeDialpad()
                placeCallWithSelectedSim(current)
            }
        }
    }

    private fun setupActiveCallBanner() {
        binding.bannerActiveCall.setOnClickListener {
            startActivity(
                Intent(this, InCallActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                },
            )
        }
    }

    private fun observeOngoingCall() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PersonalCallController.callState.collect { snapshot ->
                    if (snapshot != null && snapshot.phase != CallPhase.DISCONNECTED && snapshot.phase != CallPhase.IDLE) {
                        binding.bannerActiveCall.visibility = View.VISIBLE
                        val label = when (snapshot.phase) {
                            CallPhase.RINGING -> "Incoming: ${snapshot.primaryName}"
                            CallPhase.DIALING -> "Calling ${snapshot.primaryName}…"
                            CallPhase.HOLDING -> "${snapshot.primaryName} (On hold)"
                            else -> "Active call: ${snapshot.primaryName}"
                        }
                        binding.tvActiveCallBanner.text = label
                    } else {
                        binding.bannerActiveCall.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun reloadDeviceData() {
        lifecycleScope.launch {
            val loadedContacts = repository.loadContacts()
            val loadedRecents = repository.loadRecentCalls(loadedContacts)
            allContacts = loadedContacts
            allRecents = loadedRecents
            pushDataToAllFragments()
            if (binding.dialpadOverlay.visibility == View.VISIBLE) updateDialpadSuggestions()
            if (isSearchActive) runSearch(binding.etSearch.text?.toString().orEmpty())
        }
    }

    private fun pushDataToAllFragments() {
        favoritesFragment()?.let { syncFragment(it) }
        recentsFragment()?.let { syncFragment(it) }
        contactsFragment()?.let { syncFragment(it) }
    }

    private fun pushDataToPosition(position: Int) {
        when (position) {
            TAB_FAVORITES -> favoritesFragment()?.let { syncFragment(it) }
            TAB_RECENTS -> recentsFragment()?.let { syncFragment(it) }
            TAB_CONTACTS -> contactsFragment()?.let { syncFragment(it) }
        }
    }

    fun syncFragment(fragment: Fragment) {
        val missing = hasMissingPermissions()
        when (fragment) {
            is FavoritesFragment -> fragment.submitList(allContacts, allRecents)
            is RecentsFragment -> fragment.submitList(allRecents, missedFilterOnly, missing)
            is ContactsFragment -> fragment.submitList(allContacts, missing)
        }
    }

    fun placeCallFromFragment(number: String) = placeCallWithSelectedSim(number)

    fun showActionsFromFragment(name: String, number: String, contactId: Long?, recentId: Long?) =
        showCallerActionsSheet(name, number, contactId, recentId)

    fun openCreateContactFromFragment(number: String) = openCreateContact(number)

    fun setMissedFilterFromFragment(missedOnly: Boolean) {
        missedFilterOnly = missedOnly
        recentsFragment()?.submitList(allRecents, missedOnly, hasMissingPermissions())
    }

    fun toggleFavoriteFromFragment(contact: ContactMatchCandidate) {
        if (contact.id <= 0L) {
            openCreateContact(contact.phoneNumber)
            return
        }
        lifecycleScope.launch {
            val updated = repository.toggleFavorite(contact.id, !contact.isFavorite)
            if (updated) {
                reloadDeviceData()
            } else {
                Toast.makeText(this@MainActivity, "Allow Contacts permission to edit favorites", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun appendDialDigit(ch: Char) {
        val current = binding.dialpadView.tvDialpadInput.text?.toString().orEmpty()
        binding.dialpadView.tvDialpadInput.text = current + ch
        updateDialpadSuggestions()
    }

    private fun updateDialpadSuggestions() {
        val raw = binding.dialpadView.tvDialpadInput.text?.toString().orEmpty()
        val matches = T9DialMatcher.search(raw, allContacts, limit = 10).map { it.candidate }
        t9Adapter.submitList(matches)
        binding.rvT9Matches.visibility = if (matches.isNotEmpty()) View.VISIBLE else View.GONE
        val showCreate = raw.length >= 3 && matches.none { PhoneFormatter.phonesMatch(it.phoneNumber, raw) }
        binding.dialpadView.rowDialpadUnsaved.visibility = if (showCreate) View.VISIBLE else View.GONE
    }

    private fun openDialpad(prefillNumber: String? = null) {
        if (isSearchActive) exitSearch()
        if (!prefillNumber.isNullOrBlank()) binding.dialpadView.tvDialpadInput.text = prefillNumber
        updateDialpadSuggestions()
        updateSimBadge()
        binding.viewPager.isUserInputEnabled = false
        binding.dialpadOverlay.visibility = View.VISIBLE
        binding.fabDialpad.hide()
    }

    private fun closeDialpad() {
        binding.dialpadOverlay.visibility = View.GONE
        if (!isSearchActive) {
            binding.viewPager.isUserInputEnabled = true
            binding.fabDialpad.show()
        }
    }

    private fun hasMissingPermissions(): Boolean {
        val needed = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.CALL_PHONE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) needed.add(Manifest.permission.READ_PHONE_STATE)
        return needed.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun isDefaultDialer(): Boolean {
        val tm = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
        return packageName == tm.defaultDialerPackage
    }

    private fun promptPermissionsIfMissing() {
        if (hasMissingPermissions()) {
            val needed = mutableListOf(
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.PROCESS_OUTGOING_CALLS,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                needed.add(Manifest.permission.READ_PHONE_STATE)
                needed.add(Manifest.permission.ANSWER_PHONE_CALLS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionsLauncher.launch(needed.toTypedArray())
        } else if (!isDefaultDialer()) {
            requestDefaultDialerRole()
        }
    }

    private fun requestDefaultDialerRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(Context.ROLE_SERVICE) as? RoleManager ?: return
            if (!rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                val intent = rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)
                roleDialerLauncher.launch(intent)
            }
        } else {
            val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)
            try {
                startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun refreshSetupBanner() {
        if (isSearchActive) {
            binding.cardSetupBanner.visibility = View.GONE
            return
        }
        val missingPerms = hasMissingPermissions()
        val notDefault = !isDefaultDialer()
        when {
            missingPerms -> {
                binding.cardSetupBanner.visibility = View.VISIBLE
                binding.tvSetupBannerTitle.text = "Permissions needed"
                binding.tvSetupBannerSubtitle.text = "Contacts, Call Log and Phone access required"
                binding.btnSetupBannerAction.text = "Grant"
                binding.btnSetupBannerAction.setOnClickListener { promptPermissionsIfMissing() }
            }
            notDefault -> {
                binding.cardSetupBanner.visibility = View.VISIBLE
                binding.tvSetupBannerTitle.text = "Not set as default dialer"
                binding.tvSetupBannerSubtitle.text = "Set as default to handle incoming calls"
                binding.btnSetupBannerAction.text = "Set default"
                binding.btnSetupBannerAction.setOnClickListener { requestDefaultDialerRole() }
            }
            else -> binding.cardSetupBanner.visibility = View.GONE
        }
    }

    private fun placeCallWithSelectedSim(number: String, forceAccountIndex: Int? = null) {
        if (number.isBlank()) return
        val idx = forceAccountIndex ?: selectedAccountIndex
        val uri = Uri.fromParts("tel", number, null)
        val intent = Intent(Intent.ACTION_CALL, uri)
        if (idx != null && idx < callingAccounts.size) {
            intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, callingAccounts[idx].handle)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Cannot place call — permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateSimBadge() {
        val badge = binding.dialpadView.btnSimBadge
        badge.visibility = if (callingAccounts.size >= 2) View.VISIBLE else View.GONE
        val idx = selectedAccountIndex
        if (idx != null && idx < callingAccounts.size) {
            badge.text = callingAccounts[idx].label.take(4)
        } else if (callingAccounts.isNotEmpty()) {
            badge.text = callingAccounts[0].label.take(4)
        }
    }

    private fun showSimMenu(anchor: View) {
        if (callingAccounts.size <= 1) return
        val menu = PopupMenu(this, anchor)
        callingAccounts.forEachIndexed { index, info ->
            menu.menu.add(0, index, index, info.label)
        }
        menu.setOnMenuItemClickListener { item ->
            selectedAccountIndex = item.itemId
            updateSimBadge()
            true
        }
        menu.show()
    }

    private fun showCallerActionsSheet(
        name: String,
        number: String,
        contactId: Long?,
        recentId: Long?,
    ) {
        val dialog = BottomSheetDialog(this)
        val sheetBinding = BottomSheetCallerActionsBinding.inflate(layoutInflater)
        dialog.setContentView(sheetBinding.root)

        sheetBinding.tvSheetName.text = name.ifBlank { number }
        sheetBinding.tvSheetNumber.text = number

        sheetBinding.btnSheetCall.setOnClickListener {
            dialog.dismiss()
            placeCallWithSelectedSim(number)
        }

        if (callingAccounts.size >= 2) {
            sheetBinding.rowSheetMultiSim.visibility = View.VISIBLE
            sheetBinding.btnSheetSim1.text = callingAccounts[0].label
            sheetBinding.btnSheetSim2.text = callingAccounts[1].label
            sheetBinding.btnSheetSim1.setOnClickListener {
                dialog.dismiss()
                placeCallWithSelectedSim(number, 0)
            }
            sheetBinding.btnSheetSim2.setOnClickListener {
                dialog.dismiss()
                placeCallWithSelectedSim(number, 1)
            }
        }

        sheetBinding.btnSheetSms.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")))
        }

        val hasContact = contactId != null || allContacts.any { PhoneFormatter.phonesMatch(it.phoneNumber, number) }
        sheetBinding.btnSheetAddOrViewContact.text = if (hasContact) "View contact" else "Add to contacts"
        sheetBinding.btnSheetAddOrViewContact.setOnClickListener {
            dialog.dismiss()
            if (contactId != null) {
                val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId.toString())
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } else {
                openCreateContact(number)
            }
        }

        sheetBinding.btnSheetCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Phone number", number))
            dialog.dismiss()
            Toast.makeText(this, "Number copied", Toast.LENGTH_SHORT).show()
        }

        if (recentId != null) {
            sheetBinding.btnSheetDeleteRecent.visibility = View.VISIBLE
            sheetBinding.btnSheetDeleteRecent.setOnClickListener {
                dialog.dismiss()
                lifecycleScope.launch {
                    if (repository.deleteCallLogEntry(recentId)) reloadDeviceData()
                }
            }
        }

        dialog.show()
    }

    private fun openCreateContact(number: String) {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            if (number.isNotBlank()) putExtra(ContactsContract.Intents.Insert.PHONE, number)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "No Contacts editor installed on device", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_RECENTS, false)) {
            binding.viewPager.setCurrentItem(TAB_RECENTS, false)
            binding.bottomNav.selectedItemId = R.id.nav_recents
            closeDialpad()
            return
        }
        val schemeData = intent.data
        if (schemeData != null && schemeData.scheme == "tel") {
            val num = schemeData.schemeSpecificPart.orEmpty()
            if (num.isNotBlank()) openDialpad(num) else openDialpad()
        } else if (intent.action == Intent.ACTION_DIAL) {
            openDialpad()
        }
    }

    private fun playKeypadTone(toneType: Int) {
        if (!prefs.isKeypadTonesEnabled()) return
        try {
            if (dtmfToneGen == null) dtmfToneGen = ToneGenerator(AudioManager.STREAM_DTMF, 65)
            dtmfToneGen?.startTone(toneType, 120)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAB_FAVORITES = 0
        private const val TAB_RECENTS = 1
        private const val TAB_CONTACTS = 2
        const val EXTRA_OPEN_RECENTS = "extra_open_recents"
    }
}
