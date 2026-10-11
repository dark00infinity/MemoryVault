package com.memoryvault.app.core.common.date

import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.icu.util.ULocale
import com.memoryvault.app.testing.TestDates
import com.memoryvault.app.testing.TestDates.at
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale

/** "N units ago" for any N, in languages whose wording changes with the number. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CountedPhrasesTest {

    private val now = at(2026, Calendar.OCTOBER, 11)

    private fun daysBetween(range: LongRange): Long = (now - range.first + 12 * 3_600_000L) / 86_400_000L

    @Test
    fun `no upper limit for days`() {
        val resolver = TestDates.resolver()
        for (n in listOf(1, 31, 32, 45, 100, 365, 400, 1000)) {
            val range = resolver.resolve("saved $n days ago", now)!!.range
            assertEquals("n=$n", n.toLong(), daysBetween(range))
        }
    }

    @Test
    fun `weeks and months`() {
        val resolver = TestDates.resolver()
        val weeks = daysBetween(resolver.resolve("8 weeks ago", now)!!.range)
        assertEquals("a week starts on a fixed weekday, so it is about 8 x 7 days back", true, weeks in 50L..63L)
        val months = resolver.resolve("18 months ago", now)!!.range
        val cal = Calendar.getInstance().apply { timeInMillis = months.first }
        assertEquals(2025, cal.get(Calendar.YEAR))
        assertEquals(Calendar.APRIL, cal.get(Calendar.MONTH))
    }

    @Test
    fun `zero and absurd numbers are not dates`() {
        val resolver = TestDates.resolver()
        assertNull(resolver.resolve("0 days ago", now))
        assertNull(resolver.resolve("99999 days ago", now))
    }

    @Test
    fun `a number that is not a number does not match`() {
        assertNull(TestDates.resolver().resolve("some days ago", now))
    }

    @Test
    fun `digits of other scripts count`() {
        // Devanagari three and Arabic-Indic three
        assertEquals(3L, daysBetween(TestDates.resolver().resolve("३ days ago", now)!!.range))
        assertEquals(3L, daysBetween(TestDates.resolver().resolve("٣ days ago", now)!!.range))
    }

    /** The phone-language data must produce phrases the resolver can read back, for every count form. */
    private fun roundTrip(locale: Locale, vararg counts: Int) {
        val dates = IcuRelativeDates(listOf(locale))
        val resolver = DateResolver(dates, listOf(locale))
        val formatter = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale))
        for (n in counts) {
            val text = formatter.format(n.toDouble(), Direction.LAST, RelativeUnit.DAYS)
            val mention = resolver.resolve(text, now)
            assertNotNull("$locale n=$n text=\"$text\"", mention)
            assertEquals("$locale n=$n text=\"$text\"", n.toLong(), daysBetween(mention!!.range))
        }
    }

    @Test
    fun `english`() = roundTrip(Locale.ENGLISH, 1, 2, 5, 21, 100, 365)

    @Test
    fun `french`() = roundTrip(Locale.FRENCH, 1, 2, 5, 21, 100, 365)

    @Test
    fun `russian has several plural forms`() = roundTrip(Locale("ru"), 1, 2, 5, 11, 21, 22, 25, 101, 365)

    @Test
    fun `polish has several plural forms`() = roundTrip(Locale("pl"), 1, 2, 5, 12, 22, 25, 100)

    @Test
    fun `arabic has six plural forms`() = roundTrip(Locale("ar"), 1, 2, 3, 11, 100, 102)

    @Test
    fun `hindi`() = roundTrip(Locale("hi"), 1, 2, 5, 21, 100)

    @Test
    fun `japanese has no plurals`() = roundTrip(Locale.JAPANESE, 1, 3, 30, 100)

    @Test
    fun `german spanish and turkish`() {
        roundTrip(Locale.GERMAN, 1, 3, 20, 200)
        roundTrip(Locale("es"), 1, 3, 20, 200)
        roundTrip(Locale("tr"), 1, 3, 20, 200)
    }

    @Test
    fun `weeks months and years read back too`() {
        val locale = Locale.ENGLISH
        val resolver = DateResolver(IcuRelativeDates(listOf(locale)), listOf(locale))
        val formatter = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale))
        for (unit in listOf(RelativeUnit.WEEKS, RelativeUnit.MONTHS, RelativeUnit.YEARS)) {
            for (n in listOf(1, 3, 12)) {
                val text = formatter.format(n.toDouble(), Direction.LAST, unit)
                assertNotNull("$unit n=$n text=\"$text\"", resolver.resolve(text, now))
            }
        }
    }
}
