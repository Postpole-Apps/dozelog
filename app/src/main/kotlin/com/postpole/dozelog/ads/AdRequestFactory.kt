package com.postpole.dozelog.ads

import com.google.android.gms.ads.AdRequest

/**
 * The only place an [AdRequest] is created. No content URL, neighbouring URLs, keywords, custom
 * targeting, publisher-provided id or app-built network extras, whatever the consent state:
 * personalisation follows UMP only, and no app data ever reaches an ad request.
 */
object AdRequestFactory {
    fun build(): AdRequest = AdRequest.Builder().build()
}
