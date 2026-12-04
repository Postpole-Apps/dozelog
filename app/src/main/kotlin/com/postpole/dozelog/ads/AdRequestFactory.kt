package com.postpole.dozelog.ads

import com.google.android.gms.ads.AdRequest

/**
 * The only place an [AdRequest] is created. It carries nothing from the app: no content URL, no
 * neighbouring URLs, no keywords, no custom targeting, no publisher-provided id and no network
 * extras, whatever the consent state. Personalisation follows UMP only (no app-forced `npa`).
 */
object AdRequestFactory {
    fun build(): AdRequest = AdRequest.Builder().build()
}
