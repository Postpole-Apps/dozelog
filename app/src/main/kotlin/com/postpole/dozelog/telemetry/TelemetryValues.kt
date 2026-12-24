package com.postpole.dozelog.telemetry

/** A param value that is safe to send: a fixed enum constant, never free text or a number. */
interface TelemetryValue {
    val wire: String
}

enum class ScreenName(override val wire: String) : TelemetryValue {
    SETUP("setup"), TODAY("today"), HISTORY("history"), TRENDS("trends"), GROWTH("growth"),
    BABIES("babies"), EXPORT("export"), PDF_PREVIEW("pdf_preview"), BACKUP("backup"),
    SETTINGS("settings"), ABOUT("about"), PAYWALL("paywall"),
    TIMER_BREAST("timer_breast"), TIMER_PUMP("timer_pump"), TIMER_SLEEP("timer_sleep"),
}

enum class VolumeUnitParam(override val wire: String) : TelemetryValue {
    ML("ml"), US_FL_OZ("us_fl_oz"), UK_FL_OZ("uk_fl_oz"),
}

enum class WeightUnitParam(override val wire: String) : TelemetryValue {
    KG("kg"), LB_OZ("lb_oz"),
}

enum class ExportFormat(override val wire: String) : TelemetryValue {
    CSV("csv"), PDF("pdf"),
}

enum class ExportRangeParam(override val wire: String) : TelemetryValue {
    LAST_7_DAYS("last_7_days"), LAST_30_DAYS("last_30_days"), ALL("all"),
}

enum class LimitParam(override val wire: String) : TelemetryValue {
    BABIES("babies"), TRENDS_RANGE("trends_range"), PDF("pdf"), WIDGETS("widgets"), CUSTOM_TYPES("custom_types"),
}

enum class ProductParam(override val wire: String) : TelemetryValue {
    PRO("pro"), REMOVE_ADS("remove_ads"),
}

enum class TriggerParam(override val wire: String) : TelemetryValue {
    SETTINGS("settings"), BABIES("babies"), TRENDS_RANGE("trends_range"), PDF("pdf"), WIDGETS("widgets"),
    CUSTOM_TYPES("custom_types"), ENTRIES_MILESTONE("entries_milestone"), TRENDS_WEEK_FULL("trends_week_full"),
    GROWTH_LOGGED("growth_logged"), SECOND_BABY_ADDED("second_baby_added"),
    AUTO_ENTRIES_MILESTONE("auto_entries_milestone"), AUTO_TRENDS_WEEK_FULL("auto_trends_week_full"),
    AUTO_GROWTH_LOGGED("auto_growth_logged"), AUTO_SECOND_BABY_ADDED("auto_second_baby_added"),
}

enum class SurfaceParam(override val wire: String) : TelemetryValue {
    SHEET("sheet"), CARD("card"),
}

enum class MethodParam(override val wire: String) : TelemetryValue {
    CLOSE("close"), NOT_NOW("not_now"), SWIPE("swipe"),
}

enum class ConsentStatusParam(override val wire: String) : TelemetryValue {
    OBTAINED("obtained"), NOT_REQUIRED("not_required"),
    REQUIRED_NOT_OBTAINED("required_not_obtained"), ERROR("error"),
}

/** How many Getting started steps were done when the card was hidden (0 to 4). */
enum class StepsDoneParam(override val wire: String) : TelemetryValue {
    ZERO("0"), ONE("1"), TWO("2"), THREE("3"), FOUR("4");

    companion object {
        fun of(done: Int): StepsDoneParam = entries[done.coerceIn(0, entries.size - 1)]
    }
}

/** The only user property value: free | remove_ads | pro. */
enum class EntitlementParam(override val wire: String) : TelemetryValue {
    FREE("free"), REMOVE_ADS("remove_ads"), PRO("pro"),
}
