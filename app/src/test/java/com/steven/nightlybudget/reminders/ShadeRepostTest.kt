package com.steven.nightlybudget.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Blank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The shade is the figure the driver glances at in the car. Android 14 made an ongoing notification
 * dismissable, so the card has to put itself back rather than wait for the next launch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShadeRepostTest {

    private val context = RuntimeEnvironment.getApplication()

    private fun state(live: Boolean = true): AppState {
        val blank = Blank.state()
        return blank.copy(
            settings = blank.settings.copy(onboarded = true, liveNotificationEnabled = live),
        )
    }

    private fun manager(): NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    private fun posted(): Notification? = manager().activeNotifications
        .firstOrNull { it.id == LiveTonight.NOTIFICATION_ID }
        ?.notification

    private fun dismiss() {
        ReminderReceiver().onReceive(
            context,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_SHADE_DISMISSED),
        )
    }

    private fun post() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        LiveTonight.sync(context, state())
    }

    @Test
    fun `the shade is ongoing and says what to do when it is swiped`() {
        BudgetStore.save(context, state())
        post()

        val card = posted()
        assertNotNull(card)
        assertTrue(card!!.flags and Notification.FLAG_ONGOING_EVENT != 0)
        val delete = card.deleteIntent
        assertNotNull(delete)
        assertEquals(
            ReminderReceiver.ACTION_SHADE_DISMISSED,
            shadowOf(delete).savedIntent.action,
        )
    }

    @Test
    fun `a swipe puts the same figure back`() {
        BudgetStore.save(context, state())
        post()

        // What the swipe does to the card.
        manager().cancel(LiveTonight.NOTIFICATION_ID)
        assertNull(posted())

        // What the system broadcasts afterwards, delivered the way the manifest receiver gets it.
        dismiss()

        assertNotNull(posted())
    }

    @Test
    fun `a shade turned off in settings is not put back`() {
        BudgetStore.save(context, state(live = false))
        post()
        // Nothing was posted while the setting is off, so there is nothing to put back either.
        manager().cancel(LiveTonight.NOTIFICATION_ID)
        dismiss()

        assertNull(posted())
    }

    @Test
    fun `a shade dismissed after the setting is turned off stays gone`() {
        BudgetStore.save(context, state())
        post()
        assertNotNull(posted())

        // The driver turns the live notification off after the card has been posted.
        BudgetStore.save(context, state(live = false))
        manager().cancel(LiveTonight.NOTIFICATION_ID)
        dismiss()

        assertNull(posted())
    }
}
