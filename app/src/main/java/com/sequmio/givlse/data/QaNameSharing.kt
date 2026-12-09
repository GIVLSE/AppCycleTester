package com.sequmio.givlse.data

import android.content.Context

/** Account-scoped choice, never inferred from sign-in or QA Reports consent. */
internal class QaNameSharing(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sequmio_qa_name_sharing", Context.MODE_PRIVATE)
    fun decision(uid: String): Boolean? =
        if (prefs.contains(uid)) prefs.getBoolean(uid, false) else null
    fun set(uid: String, share: Boolean) { require(uid.isNotBlank()); prefs.edit().putBoolean(uid, share).apply() }
    fun clear(uid: String) { prefs.edit().remove(uid).apply() }
}
