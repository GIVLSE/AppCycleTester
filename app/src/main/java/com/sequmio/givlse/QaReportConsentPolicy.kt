package com.sequmio.givlse

internal object QaReportConsentPolicy {
    fun shouldPrompt(signedIn: Boolean, hasDecision: Boolean, alreadyPresented: Boolean, canPresent: Boolean): Boolean =
        signedIn && !hasDecision && !alreadyPresented && canPresent
}
