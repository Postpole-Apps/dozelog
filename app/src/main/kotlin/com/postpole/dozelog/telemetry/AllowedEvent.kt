package com.postpole.dozelog.telemetry

/**
 * Every param name that may ever be sent, with the complete set of values it may take.
 * [values] is empty and [allowsBoolean] true for a Boolean-valued param.
 * Changing anything here changes the allowlist and fails `TelemetryAllowlistTest` until
 * `telemetry-allowlist.json` is edited in the same PR.
 */
enum class AllowedParam(
    val wire: String,
    val values: List<TelemetryValue> = emptyList(),
    val allowsBoolean: Boolean = false,
) {
    SCREEN("screen", ScreenName.entries),
    UNITS_VOLUME("units_volume", VolumeUnitParam.entries),
    UNITS_WEIGHT("units_weight", WeightUnitParam.entries),
    FORMAT("format", ExportFormat.entries),
    RANGE("range", ExportRangeParam.entries),
    LIMIT("limit", LimitParam.entries),
    PRODUCT("product", ProductParam.entries),
    TRIGGER("trigger", TriggerParam.entries),
    SURFACE("surface", SurfaceParam.entries),
    METHOD("method", MethodParam.entries),
    STATUS("status", ConsentStatusParam.entries),
    STEPS_DONE("steps_done", StepsDoneParam.entries),
    ;

    fun accepts(value: Any): Boolean = when (value) {
        is Boolean -> allowsBoolean
        is TelemetryValue -> values.any { it === value }
        else -> false
    }
}

/** Every event that may be sent, with the only params it may carry (none for most). */
enum class AllowedEvent(val wire: String, val params: Set<AllowedParam> = emptySet()) {
    APP_OPEN("app_open"),
    FIRST_LAUNCH("first_launch"),
    SCREEN_VIEW("screen_view", setOf(AllowedParam.SCREEN)),
    ONBOARDING_COMPLETE("onboarding_complete", setOf(AllowedParam.UNITS_VOLUME, AllowedParam.UNITS_WEIGHT)),
    ONBOARDING_CHECKLIST_HIDDEN("onboarding_checklist_hidden", setOf(AllowedParam.STEPS_DONE)),
    ENTRY_SAVED("entry_saved"),
    EXPORT_COMPLETED("export_completed", setOf(AllowedParam.FORMAT)),
    EXPORT_SHARED("export_shared", setOf(AllowedParam.RANGE)),
    BACKUP_CREATED("backup_created"),
    RESTORE_COMPLETED("restore_completed"),
    DATA_DELETED("data_deleted"),
    FREE_LIMIT_HIT("free_limit_hit", setOf(AllowedParam.LIMIT)),
    PRO_SCREEN_VIEW("pro_screen_view", setOf(AllowedParam.TRIGGER, AllowedParam.PRODUCT)),
    PURCHASE_STARTED("purchase_started", setOf(AllowedParam.TRIGGER, AllowedParam.PRODUCT)),
    PURCHASE("purchase", setOf(AllowedParam.TRIGGER, AllowedParam.PRODUCT)),
    PURCHASE_RESTORED("purchase_restored", setOf(AllowedParam.PRODUCT)),
    REMOVE_ADS_PAYWALL_VIEW("remove_ads_paywall_view"),
    REMOVE_ADS_PURCHASE_START("remove_ads_purchase_start"),
    REMOVE_ADS_PURCHASE_SUCCESS("remove_ads_purchase_success"),
    REMOVE_ADS_PURCHASE_FAIL("remove_ads_purchase_fail"),
    ADS_CONSENT_RESULT("ads_consent_result", setOf(AllowedParam.STATUS)),
    PRO_PROMPT_SHOWN("pro_prompt_shown", setOf(AllowedParam.TRIGGER, AllowedParam.SURFACE)),
    PRO_PROMPT_DISMISSED(
        "pro_prompt_dismissed",
        setOf(AllowedParam.TRIGGER, AllowedParam.SURFACE, AllowedParam.METHOD),
    ),
    PRO_PROMPT_CTA_TAP("pro_prompt_cta_tap", setOf(AllowedParam.TRIGGER, AllowedParam.SURFACE)),
}
