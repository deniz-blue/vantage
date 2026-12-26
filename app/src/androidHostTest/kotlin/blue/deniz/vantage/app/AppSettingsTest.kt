package blue.deniz.vantage.app

import blue.deniz.vantage.core.SubscribedCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.TimeZone

private val UNI = SubscribedCalendar.Link("https://example.com/uni.ics")
private val CLUB = SubscribedCalendar.Link("https://example.com/club.ics")
private val PHONE_CALENDAR = SubscribedCalendar.OnDevice(3)

private class InMemoryStorage : KeyValueStorage {
    private val values = mutableMapOf<String, String>()
    override fun read(key: String) = values[key]
    override fun write(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
    override fun keys() = values.keys.toSet()
}

private fun settingsWith(vararg calendars: SubscribedCalendar) =
    AppSettings(InMemoryStorage(), TimeZone.of("Europe/Vilnius")).apply { changeSubscribedCalendars(calendars.toList()) }

class AppSettingsTest {
    @Test
    fun phoneCalendarsStayOutOfABackup() {
        val restored = settingsWith()

        restored.replacePortableValues(settingsWith(UNI, PHONE_CALENDAR).portableValues())

        assertEquals(listOf<SubscribedCalendar>(UNI), restored.subscribedCalendars)
    }

    @Test
    fun importingAddsToTheCalendarsSubscribedHere() {
        val here = settingsWith(UNI, PHONE_CALENDAR)

        here.replacePortableValues(settingsWith(CLUB, UNI).portableValues())

        assertEquals(listOf(UNI, PHONE_CALENDAR, CLUB), here.subscribedCalendars)
    }

    @Test
    fun aNewDeviceTimeZoneIsUsedUnlessOneWasChosen() {
        val settings = settingsWith()

        settings.detectTimeZone(TimeZone.of("Asia/Tokyo"))

        assertEquals(TimeZone.of("Asia/Tokyo"), settings.timeZone)

        settings.changeTimeZone(TimeZone.of("Europe/Vilnius"))
        settings.detectTimeZone(TimeZone.of("Europe/Riga"))

        assertEquals(TimeZone.of("Europe/Vilnius"), settings.timeZone)
    }

    @Test
    fun aPhoneCalendarInAnOlderBackupIsIgnored() {
        val here = settingsWith(UNI)

        here.replacePortableValues(mapOf("subscribedCalendars" to """[{"type":"device","calendarId":9}]"""))

        assertEquals(listOf<SubscribedCalendar>(UNI), here.subscribedCalendars)
    }
}
