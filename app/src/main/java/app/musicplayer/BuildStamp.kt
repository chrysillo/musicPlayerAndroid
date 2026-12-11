package app.musicplayer

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The version and when this copy was installed, e.g. "0.1 · 11 Dec 15:56", so the phone and the
 * car can show which build is running.
 */
object BuildStamp {
    fun of(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return format(info.versionName ?: "", info.lastUpdateTime)
    }

    fun format(version: String, installedAt: Long, locale: Locale = Locale.UK): String =
        "$version · " + SimpleDateFormat("d MMM HH:mm", locale).format(Date(installedAt))
}
