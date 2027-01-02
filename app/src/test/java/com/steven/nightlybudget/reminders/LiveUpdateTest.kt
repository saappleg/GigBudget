package com.steven.nightlybudget.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import com.steven.nightlybudget.QuickEntryActivity
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Tonight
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
import java.time.LocalDate

/**
 * A live update is Android's lock-screen activity: an ongoing card that asks to be promoted is
 * lifted to the top of the shade, kept expanded, mirrored on the lock screen and summarised in a
 * status chip. The ask was in the code from 10.0 but the manifest never declared
 * `POST_PROMOTED_NOTIFICATIONS`, and the platform ignores the request without an error — so these
 * hold the request, the chip figure and the bar that goes with it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveUpdateTest {

    private val context = RuntimeEnvironment.getApplication()

    /** The night the app is posting for, which is what the bill has to land on. */
    private val tonightNight: LocalDate = Dates.nightDate(Blank.state().settings.nightCutoffHour)

    private fun state(
        balances: Map<Account, Long> = emptyMap(),
        itemCents: Long? = null,
    ): AppState {
        val blank = Blank.state()
        return blank.copy(
            balances = balances,
            items = listOfNotNull(
                itemCents?.let { cents ->
                    BudgetItem(
                        id = "rent",
                        name = "Rental",
                        amountCents = cents,
                        dueDate = Dates.key(tonightNight.plusDays(1)),
                    )
                },
            ),
            settings = blank.settings.copy(
                onboarded = true,
                liveNotificationEnabled = true,
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = setOf(tonightNight.dayOfWeek),
            ),
        )
    }

    private fun post(state: AppState): Notification {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        BudgetStore.save(context, state)
        LiveTonight.sync(context, state)
        val posted = context.getSystemService(NotificationManager::class.java)
            .activeNotifications
            .firstOrNull { it.id == LiveTonight.NOTIFICATION_ID }
            ?.notification
        assertNotNull(posted)
        return posted!!
    }

    @Test
    fun `the card asks Android to promote it to a live update`() {
        val card = post(state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L))

        assertTrue(card.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
        // Promotion needs an ongoing notification with a title and no custom RemoteViews.
        assertTrue(card.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull(card.extras.getCharSequence(Notification.EXTRA_TITLE))
    }

    @Test
    fun `the card offers Uber, Lyft and Tip as three plain buttons`() {
        val card = post(state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L))

        val actions = card.actions.orEmpty().toList()
        assertEquals(listOf("Uber", "Lyft", "Tip"), actions.map { it.title.toString() })
        // Android's promoted-ongoing template skips any action carrying a remote input — the reason
        // the live update showed Tip alone when Uber and Lyft were reply fields.
        actions.forEach { assertNull(it.remoteInputs) }

        // Each button opens the floating pad, not the app, and says which platform it was for.
        val uber = shadowOf(actions[0].actionIntent).savedIntent
        assertEquals(QuickEntryActivity::class.java.name, uber.component?.className)
        assertEquals("UBER", uber.getStringExtra(QuickEntryActivity.EXTRA_PLATFORM))
        assertEquals(
            QuickEntryActivity.MODE_FARE,
            uber.getStringExtra(QuickEntryActivity.EXTRA_MODE),
        )
        val lyft = shadowOf(actions[1].actionIntent).savedIntent
        assertEquals(QuickEntryActivity::class.java.name, lyft.component?.className)
        assertEquals("LYFT", lyft.getStringExtra(QuickEntryActivity.EXTRA_PLATFORM))
        val tip = shadowOf(actions[2].actionIntent).savedIntent
        assertEquals(QuickEntryActivity::class.java.name, tip.component?.className)
        assertEquals(
            QuickEntryActivity.MODE_TIP,
            tip.getStringExtra(QuickEntryActivity.EXTRA_MODE),
        )
    }

    @Test
    fun `the card carries a picture and reads on the lock screen`() {
        val card = post(state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L))

        // The promoted template refuses a custom layout, so the large icon is the only image a live
        // update can carry — without one the card is three lines of type and a bar.
        assertNotNull("the live update should carry a picture", card.getLargeIcon())
        assertEquals(Notification.VISIBILITY_PUBLIC, card.visibility)
        assertEquals(Notification.CATEGORY_PROGRESS, card.category)
        // A phone too old for the segmented bar still gets the whole line instead of a cut one.
        assertNotNull(card.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
    }

    @Test
    fun `the chip carries the figure alone, not the sentence`() {
        val document = state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L)
        val card = post(document)
        val number = Tonight.of(document, tonightNight)

        assertEquals("$300", number.chipLabel)
        assertEquals(number.chipLabel, card.extras.getString("android.shortCriticalText"))
    }

    @Test
    fun `the bar shows how much of the night is already covered`() {
        val card = post(state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L))

        // $100 in hand against a $400 night is a quarter of the way.
        assertEquals(100, card.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(25, card.extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    fun `a covered night advances the live update to the next scheduled target`() {
        val document = state(balances = mapOf(Account.UBER to 45_000L), itemCents = 40_000L)
        val card = post(document)
        val number = Tonight.display(document, tonightNight)

        assertEquals(tonightNight.plusDays(7), number.targetDate)
        // The one-time bill was already allocated to the first night. It does not
        // become a second $400 target when the display advances.
        assertEquals(0L, number.remainingCents)
        assertEquals("Nothing due ${Dates.short(number.targetDate)}", number.title)
        assertEquals(number.title, card.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("None", number.chipLabel)
        assertEquals(number.chipLabel, card.extras.getString("android.shortCriticalText"))
        assertEquals(0, card.extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    fun `a large night still fits the status chip`() {
        // A chip prints its whole text only under seven characters, so "$2,500.00" would be cut to
        // something that means nothing. The figure is shortened, the card keeps the exact one.
        val number = Tonight.of(state(itemCents = 250_000L), tonightNight)

        assertTrue(number.chipLabel.length <= 7)
        assertTrue(number.chipLabel.startsWith("$"))
        assertEquals("$2.5k", Money.compact(250_000L))
        assertEquals("$84", Money.compact(8_400L))
        assertEquals("$84.50", Money.compact(8_450L))
        assertEquals("$12k", Money.compact(1_200_000L))
    }

    @Test
    fun `every system restoration event brings the card back without opening the app`() {
        // Reboot, package replacement, clock changes and exact-alarm permission changes all lose
        // armed work. Each broadcast must rebuild the live surface without opening the app.
        val document = state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L)
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        BudgetStore.save(context, document)
        val manager = context.getSystemService(NotificationManager::class.java)
        ReminderBootReceiver.RESTORED.forEach { action ->
            manager.cancelAll()
            assertNull(
                "the card has to be gone before $action is meaningful",
                manager.activeNotifications.firstOrNull { it.id == LiveTonight.NOTIFICATION_ID },
            )

            ReminderBootReceiver().onReceive(context, Intent(action))

            assertNotNull(
                "$action should restore the live card",
                manager.activeNotifications.firstOrNull { it.id == LiveTonight.NOTIFICATION_ID },
            )
        }
    }

    @Test
    fun `disabled live updates stay off after a system restoration event`() {
        val document = state(balances = mapOf(Account.UBER to 10_000L), itemCents = 40_000L).copy(
            settings = Blank.state().settings.copy(
                remindersEnabled = false,
                paceAlertEnabled = false,
                liveNotificationEnabled = false,
            ),
        )
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        BudgetStore.save(context, document)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()

        ReminderBootReceiver().onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))

        assertNull(manager.activeNotifications.firstOrNull { it.id == LiveTonight.NOTIFICATION_ID })
    }

    @Test
    fun `nothing due draws no bar`() {
        val document = state()
        val card = post(document)

        assertEquals("None", Tonight.of(document, tonightNight).chipLabel)
        assertEquals(0, card.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }
}
