package com.swastik.dialer.ui

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import androidx.appcompat.widget.AppCompatEditText

/**
 * Search EditText that intercepts system Back key before IME closes so one Back press
 * dismisses both the soft keyboard and active search mode cleanly.
 */
class SearchEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.editTextStyle,
) : AppCompatEditText(context, attrs, defStyleAttr) {

    var onImeBackPressed: (() -> Unit)? = null

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event?.action == KeyEvent.ACTION_UP) {
            onImeBackPressed?.invoke()
            return true
        }
        return super.onKeyPreIme(keyCode, event)
    }
}
