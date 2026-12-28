package fr.matthieu_lebihan.echecs.learn

import fr.matthieu_lebihan.echecs.common.data.MemoryKeyValueStore
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderSchedulerTest {
    private class FakePlatform(var allowed: Boolean = true) : ReminderPlatform {
        var scheduled: Long? = null
        var notified = 0

        override fun notificationsAllowed() = allowed
        override fun schedule(atMillis: Long) {
            scheduled = atMillis
        }

        override fun cancel() {
            scheduled = null
        }

        override fun notifyReminder() {
            notified += 1
        }
    }

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 16)

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).toInstant(zone).toEpochMilli()

    private var now = at(today, 10)
    private val store = MemoryKeyValueStore()
    private val platform = FakePlatform()

    private fun scheduler() = ReminderScheduler(store, platform, { now }, { zone })

    @Test
    fun heuresDesRappels() {
        val times = ReminderScheduler.fireTimes(now, zone, 19 * 60, doneToday = false)
        assertEquals((0L until 7L).map { at(today.plusDays(it), 19) }, times)

        // Missions faites : pas de rappel aujourd'hui.
        assertEquals((1L until 7L).map { at(today.plusDays(it), 19) }, ReminderScheduler.fireTimes(now, zone, 19 * 60, doneToday = true))
        // Heure déjà passée : pas de rappel aujourd'hui non plus.
        assertEquals((1L until 7L).map { at(today.plusDays(it), 9, 30) }, ReminderScheduler.fireTimes(now, zone, 9 * 60 + 30, doneToday = false))
    }

    @Test
    fun desactiveParDefaut() {
        val scheduler = scheduler()
        assertFalse(scheduler.isEnabled)
        assertEquals(19 * 60, scheduler.minutes)
        scheduler.reschedule(doneToday = false)
        assertNull(platform.scheduled)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun activationEtPersistance() {
        val scheduler = scheduler()
        scheduler.changeEnabled(true)
        assertTrue(scheduler.isEnabled)
        assertFalse(scheduler.isDenied)
        assertEquals(at(today, 19), platform.scheduled)
        assertEquals(7, scheduler.pendingCount)

        scheduler.changeTime(8, 15)
        assertEquals(at(today.plusDays(1), 8, 15), platform.scheduled)
        assertEquals(6, scheduler.pendingCount)

        val reloaded = scheduler()
        assertTrue(reloaded.isEnabled)
        assertEquals(8 * 60 + 15, reloaded.minutes)
        assertEquals(6, reloaded.pendingCount)

        reloaded.changeEnabled(false)
        assertFalse(reloaded.isEnabled)
        assertNull(platform.scheduled)
        assertEquals(0, reloaded.pendingCount)
    }

    @Test
    fun refusDuSysteme() {
        platform.allowed = false
        val scheduler = scheduler()
        scheduler.changeEnabled(true)
        assertFalse(scheduler.isEnabled)
        assertTrue(scheduler.isDenied)
        assertNull(platform.scheduled)

        platform.allowed = true
        scheduler.changeEnabled(true)
        assertTrue(scheduler.isEnabled)
        assertFalse(scheduler.isDenied)

        // Autorisation retirée ensuite dans les réglages : plus rien n'est planifié.
        platform.allowed = false
        scheduler.reschedule(doneToday = false)
        assertTrue(scheduler.isDenied)
        assertNull(platform.scheduled)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun missionsFaitesAujourdhui() {
        val scheduler = scheduler()
        scheduler.changeEnabled(true)
        scheduler.reschedule(doneToday = true)
        assertEquals(at(today.plusDays(1), 19), platform.scheduled)
        assertEquals(6, scheduler.pendingCount)
    }

    @Test
    fun declenchementPuisSuivant() {
        val scheduler = scheduler()
        scheduler.changeEnabled(true)
        now = at(today, 19)
        scheduler.fire()
        assertEquals(1, platform.notified)
        assertEquals(at(today.plusDays(1), 19), platform.scheduled)
        assertEquals(6, scheduler.pendingCount)

        // Un réveil qui sonne sans rappel dû n'affiche rien.
        now = at(today.plusDays(1), 12)
        scheduler.fire()
        assertEquals(1, platform.notified)
        assertEquals(at(today.plusDays(1), 19), platform.scheduled)
    }

    @Test
    fun rearmementApresRedemarrage() {
        scheduler().changeEnabled(true)
        platform.scheduled = null
        now = at(today.plusDays(2), 20)
        val afterBoot = scheduler()
        afterBoot.rearm()
        assertEquals(at(today.plusDays(3), 19), platform.scheduled)
        assertEquals(4, afterBoot.pendingCount)
        assertEquals("les rappels manqués pendant l'arrêt ne sont pas rejoués", 0, platform.notified)
    }
}
