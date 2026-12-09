package app.bansho.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.bansho.ui.library.describeTime
import com.google.common.truth.Truth.assertThat
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How a card says when its notebook was last written in. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en-rUS")
class DescribeTimeTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val now = at(2026, 12, 9, 14, 30)

    /** The system sets a narrow no-break space before "AM"; the tests read it as a plain one. */
    private fun say(time: Long) = describeTime(context, time, now).replace('\u202F', ' ').replace('\u00A0', ' ')

    @Test
    fun earlierTodayIsCalledToday() {
        assertThat(say(at(2026, 12, 9, 5, 57))).isEqualTo("Today, 5:57 AM")
    }

    @Test
    fun theDayBeforeIsYesterdayEvenWhenLessThanADayAgo() {
        assertThat(say(at(2026, 12, 8, 21, 2))).isEqualTo("Yesterday, 9:02 PM")
        assertThat(say(at(2026, 12, 8, 0, 5))).isEqualTo("Yesterday, 12:05 AM")
    }

    @Test
    fun olderDaysThisYearGiveTheDateAndTheTimeWithoutAYear() {
        val said = say(at(2026, 10, 13, 10, 8))
        assertThat(said).isEqualTo("Oct 13, 10:08 AM")
    }

    @Test
    fun anotherYearGivesTheDateAlone() {
        assertThat(say(at(2025, 3, 26, 13, 29))).isEqualTo("Mar 26, 2025")
    }
}
