package com.chanukah.light30

import android.icu.util.Calendar
import android.icu.util.HebrewCalendar
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Works out which night of Chanukah it is, using the Hebrew calendar built into Android. */
object Chanukah {

    private fun isTwentyFifthOfKislev(date: LocalDate): Boolean {
        val noon = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val cal = HebrewCalendar()
        cal.timeInMillis = noon
        return cal.get(Calendar.MONTH) == HebrewCalendar.KISLEV && cal.get(Calendar.DATE) == 25
    }

    /**
     * Night number (1..8) for the EVENING of the given civil date, or 0 if it isn't Chanukah.
     * The Hebrew day starts at nightfall, so the evening of [date] belongs to the Hebrew date [date]+1.
     */
    fun nightForEvening(date: LocalDate): Int {
        val tomorrow = date.plusDays(1)
        for (k in 0..7) {
            if (isTwentyFifthOfKislev(tomorrow.minusDays(k.toLong()))) return k + 1
        }
        return 0
    }

    /** Tonight's candle number; shortly after midnight it still counts as the previous evening. */
    fun tonight(): Int {
        val now = ZonedDateTime.now()
        val d = if (now.hour < 3) now.toLocalDate().minusDays(1) else now.toLocalDate()
        return nightForEvening(d)
    }
}
