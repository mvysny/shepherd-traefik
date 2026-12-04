package com.github.mvysny.shepherd.web.ui.components

import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.componentColumn
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.shepherd.web.backend.containsWhitespaces
import com.vaadin.flow.component.Component
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.confirmdialog.ConfirmDialog
import com.vaadin.flow.component.grid.ColumnTextAlign
import com.vaadin.flow.component.grid.Grid
import com.vaadin.flow.component.icon.VaadinIcon
import com.vaadin.flow.component.notification.Notification
import com.vaadin.flow.component.notification.NotificationVariant
import com.vaadin.flow.data.binder.Binder
import com.vaadin.flow.data.binder.ValidationResult
import com.vaadin.flow.data.binder.Validator
import com.vaadin.flow.data.binder.ValueContext
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Adds a column of small icon buttons, each calling [onClick] with its row's item. The column's key is
 * the icon's name in lowercase, so a grid holds an icon once: `grid._clickRenderer(0, "trash")`.
 * Add such columns last, so that a row's actions sit at its end.
 */
fun <T> (@VaadinDsl Grid<T>).iconButtonColumn(
    icon: VaadinIcon,
    tooltip: String,
    onClick: (T) -> Unit
): Grid.Column<T> = componentColumn({ item ->
    button(icon = icon.create()) {
        this.onClick { onClick(item) }
        addThemeVariants(ButtonVariant.TERTIARY, ButtonVariant.SMALL)
        setTooltipText(tooltip)
        setAriaLabel(tooltip)
    }
}) {
    key = icon.name.lowercase()
    width = "48px"
    flexGrow = 0
    textAlign = ColumnTextAlign.END
}

/**
 * The threads [refreshEvery] ticks on. A few, since a tick may wait a second for `docker stats`,
 * and one open page mustn't hold back another's.
 */
private val refresher: ScheduledExecutorService = Executors.newScheduledThreadPool(4, object : ThreadFactory {
    private val count = AtomicInteger()
    override fun newThread(r: Runnable) = Thread(r, "ui-refresher-${count.incrementAndGet()}").apply { isDaemon = true }
})

private val log = LoggerFactory.getLogger("com.github.mvysny.shepherd.web.ui.components.VaadinUtils")

/**
 * Calls [refresh] when this component attaches, then every [period] until it detaches, through
 * [com.vaadin.flow.component.UI.access]: with push, the browser shows the change at once.
 *
 * ```
 * refreshEvery(Duration.ofSeconds(2)) { disk.show(Services.get().projects.getStats().diskUsage) }
 * ```
 */
fun Component.refreshEvery(period: Duration, refresh: () -> Unit) {
    refreshEvery(period, {}) { refresh() }
}

/**
 * [refreshEvery] for figures slow to read: each tick calls [read] off the session's lock, which
 * only [show] holds, so a page stays responsive while Docker answers.
 *
 * ```
 * refreshEvery(Duration.ofSeconds(2), { projects.getRunMetrics(id) }) { usage -> memory.show(...) }
 * ```
 *
 * A tick whose [read] throws is logged and skipped; the next one tries again. On attach both run
 * at once, under the lock, so the page shows its figures as it opens.
 */
fun <T> Component.refreshEvery(period: Duration, read: () -> T, show: (T) -> Unit) {
    var task: ScheduledFuture<*>? = null
    addAttachListener { e ->
        show(read())
        val ui = e.ui
        task = refresher.scheduleWithFixedDelay({
            try {
                val value = read()
                ui.access { if (isAttached) show(value) }
            } catch (ex: Exception) {
                // thrown out of here, it would cancel every later tick
                log.warn("A periodic refresh of a ${javaClass.simpleName} failed", ex)
            }
        }, period.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS)
    }
    addDetachListener { task?.cancel(false) }
}

/**
 * Calls [refresh] when this component attaches, then after each change that [addChangeListener]'s
 * source reports until it detaches, through [com.vaadin.flow.component.UI.access]:
 *
 * ```
 * refreshOnChange({ Services.get().builder.addChangeListener(it) }) { showBuilds() }
 * ```
 *
 * @param addChangeListener registers the listener it's handed, and returns what removes it.
 */
fun Component.refreshOnChange(addChangeListener: (() -> Unit) -> AutoCloseable, refresh: () -> Unit) {
    var registration: AutoCloseable? = null
    addAttachListener { e ->
        refresh()
        val ui = e.ui
        // access, never accessSynchronously: the change comes on the build thread or in another
        // session's request, and neither may wait for this session's lock. The check skips a change
        // queued just before the detach, say by the delete that leaves the project's page.
        registration = addChangeListener { ui.access { if (isAttached) refresh() } }
    }
    addDetachListener {
        registration?.close()
        registration = null
    }
}

/**
 * Asks [question] and calls [onYes] once the user confirms with [confirmText]. A [destructive] action,
 * one that can't be undone, gets a red button.
 */
fun confirmDialog(question: String, confirmText: String = "Yes", destructive: Boolean = false, onYes: () -> Unit) {
    val dialog = ConfirmDialog("", question, confirmText, { onYes() }, "Cancel", { it.source.close() })
    if (destructive) dialog.setConfirmButtonTheme("error primary")
    dialog.open()
}

fun showErrorNotification(message: String) {
    val n = Notification(message)
    n.addThemeVariants(NotificationVariant.ERROR)
    n.position = Notification.Position.TOP_CENTER
    n.duration = 5000
    n.open()
}

fun showInfoNotification(message: String) {
    val n = Notification(message)
    n.addThemeVariants(NotificationVariant.SUCCESS)
    n.position = Notification.Position.BOTTOM_START
    n.duration = 4000
    n.open()
}

data class CompositeValidator<T>(val validators: List<Validator<in T?>>) : Validator<T?> {
    override fun apply(
        value: T?,
        context: ValueContext?
    ): ValidationResult {
        val firstError = validators.asSequence()
            .map { it.apply(value, context) }
            .firstOrNull { it.isError } ?: ValidationResult.ok()
        return firstError
    }
}

fun <T> Validator<T?>.and(other: Validator<T?>): Validator<T?> = CompositeValidator(listOf(this, other))

class StringContainsNoWhitespacesValidator(val errorMessage: String = "must not contain whitespaces") : Validator<String?> {
    override fun apply(
        value: String?,
        context: ValueContext?
    ): ValidationResult {
        if (value != null && value.containsWhitespaces()) {
            return ValidationResult.error(errorMessage)
        }
        return ValidationResult.ok()
    }
}

fun <BEAN> Binder.BindingBuilder<BEAN, String?>.validateNoWhitespaces(
    errorMessage: String = "must not contain whitespaces"
): Binder.BindingBuilder<BEAN, String?> =
    withValidator(StringContainsNoWhitespacesValidator(errorMessage))
