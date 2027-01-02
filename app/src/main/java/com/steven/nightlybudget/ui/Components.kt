package com.steven.nightlybudget.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun Long.toLocalDateUtc(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

fun String.toCentsOrZero(): Long? = if (isBlank()) 0L else Money.parseToCents(this)

/** Keep dialog actions visible while the form scrolls at large text sizes. */
@Composable
fun Modifier.scrollDialogContent(): Modifier = verticalScroll(rememberScrollState())

/**
 * The app's one panel treatment, now a real Material 3 card: a large-radius tonal container with no
 * elevation, because Expressive separates groups by colour and shape rather than by shadow.
 * Repeated across screens so lists read as a single instrument panel.
 */
@Composable
fun PanelCard(
    modifier: Modifier = Modifier,
    container: Color = Color.Unspecified,
    content: @Composable () -> Unit,
) {
    Card(
        // A hairline in the outline role: tonal cards on a tonal paper need an edge to read as
        // panels, and it is lighter than any shadow the Expressive system would use.
        modifier = modifier.border(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            shape = MaterialTheme.shapes.large,
        ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (container == Color.Unspecified) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                container
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        content()
    }
}

/**
 * The tactile cue the panels were missing: a held control rests at 0.96 and springs back when it is
 * released or the touch turns into a scroll. Compose drops the animation by itself when the phone is
 * set to remove animations, and the ripple still carries the press state on its own, so motion is
 * never the only feedback.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    // The theme's expressive spatial curve rather than a hand-picked spring, so a held button
    // moves on the same curve as every platform control beside it.
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Expressive section rule: a lime marker, a bold section name, and the count in a tonal pill.
 */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier = modifier.fillMaxWidth().semantics { heading() }.padding(top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = CircleShape,
            ) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Money set as a headline figure: whole dollars carry the weight, the cents step down so the eye
 * lands on the size of the number rather than its exact pennies.
 */
@Composable
fun MoneyFigure(
    cents: Long,
    color: Color,
    modifier: Modifier = Modifier,
    dollarsStyle: TextStyle = MaterialTheme.typography.displaySmall,
    centsStyle: TextStyle = MaterialTheme.typography.titleMedium,
) {
    val formatted = Money.format(cents)
    val dot = formatted.lastIndexOf('.')
    val dollars = if (dot >= 0) formatted.substring(0, dot) else formatted
    val fraction = if (dot >= 0) formatted.substring(dot) else ""
    // Both runs sit on one shared baseline rather than a guessed bottom padding, so the cents stay
    // level with the dollars at every font scale instead of drifting off at large text sizes.
    // The row is one accessibility node: split into two texts, a screen reader reads "$114" and
    // then ".00" as separate amounts.
    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = Money.format(cents)
        },
    ) {
        Text(
            text = dollars,
            style = dollarsStyle,
            color = color,
            modifier = Modifier.alignByBaseline(),
        )
        if (fraction.isNotEmpty()) {
            Text(
                text = fraction,
                style = centsStyle,
                color = color.copy(alpha = 0.65f),
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

/** A small labelled figure, used in pairs inside panels. */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    valueStyle: TextStyle = MaterialTheme.typography.titleMedium,
) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = labelColor)
        Spacer(Modifier.height(3.dp))
        Text(value, style = valueStyle, color = valueColor)
    }
}

/**
 * The Expressive progress bar: the platform's own determinate wavy indicator, at the app's thicker
 * stroke, so its amplitude, travelling wave, rounded stop indicator, motion and progress semantics
 * are Material's rather than a copy of them. Only the fill is eased here, because a new value should
 * arrive with the theme's motion rather than jump.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GaugeBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    /** Spoken alongside the percentage, because the bar's length is not readable non-visually. */
    label: String? = null,
) {
    val fraction = progress.coerceIn(0f, 1f)
    val fill by animateFloatAsState(
        targetValue = fraction,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "gaugeFill",
    )
    val stroke = with(LocalDensity.current) {
        Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
    }

    LinearWavyProgressIndicator(
        progress = { fill },
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                if (label != null) contentDescription = label
            },
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        stroke = stroke,
        trackStroke = stroke,
        gapSize = 2.dp,
        wavelength = 30.dp,
        stopSize = 10.dp,
    )
}

/**
 * Work happening on this phone, drawn with the Expressive loader: the shape morphs while a
 * screenshot is read, so the wait is visible without a percentage nobody can measure. The line of
 * type beside it says what is being read and that nothing left the device.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InlineLoading(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        LoadingIndicator(modifier = Modifier.size(18.dp), color = color)
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The app's one text field. Every input — a fare, a shift's earnings, miles, a bill's name — is drawn
 * by this, so a form cannot end up as a stack of stock boxes: the label sits above the field as a
 * quiet micro-label instead of floating inside it, the box is a tonal well with the theme's small
 * corner, the border only lights up when the field has focus, and the value is set in the app's own
 * type size. The caller keeps the Material parameter names, so a field is readable at the call site.
 */
@OptIn(ExperimentalMaterial3Api::class)
/** The label that sits above a field, in the form's own micro-label type. */
@Composable
private fun FieldLabel(label: @Composable (() -> Unit)) {
    val colours = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) {
        ProvideTextStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)) {
            Box(Modifier.padding(start = 4.dp, bottom = 5.dp)) { label() }
        }
    }
}

/**
 * Label above, field, supporting line below — the arrangement every field in the app shares.
 * Supporting text keeps the type and the error colour Material's own text fields give it, so a
 * hand-drawn field and an OutlinedTextField read the same.
 */
@Composable
private fun FieldShell(
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) FieldLabel(label)
        content()
        if (supportingText != null) {
            val tone = if (isError) colours.error else colours.onSurfaceVariant
            CompositionLocalProvider(LocalContentColor provides tone) {
                ProvideTextStyle(MaterialTheme.typography.bodySmall) {
                    Box(Modifier.padding(start = 16.dp, top = 4.dp)) { supportingText() }
                }
            }
        }
    }
}

@Composable
fun BudgetField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    shape: Shape = MaterialTheme.shapes.small,
    focusRequester: FocusRequester? = null,
    fieldModifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    // The label above the box, rather than a floating label that jumps to the border as soon as a
    // digit is typed. Asked for in the field's own type so a form scans as a list of labelled values.
    FieldShell(
        modifier = modifier,
        label = label,
        supportingText = supportingText,
        isError = isError,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier
                .fillMaxWidth()
                .then(
                    if (focusRequester != null) Modifier.focusRequester(focusRequester)
                    else Modifier,
                ),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            placeholder = placeholder?.let { content ->
                {
                    CompositionLocalProvider(
                        LocalContentColor provides colours.onSurfaceVariant.copy(alpha = 0.55f),
                    ) {
                        ProvideTextStyle(textStyle) { content() }
                    }
                }
            },
            // The dollar sign and any unit sit in the value's own type, muted, so a figure reads as
            // "$ 60.00 mi" rather than as text with brackets around it.
            prefix = prefix?.let { content ->
                {
                    CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) {
                        ProvideTextStyle(textStyle) { content() }
                    }
                }
            },
            suffix = suffix?.let { content ->
                {
                    CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) {
                        ProvideTextStyle(textStyle) { content() }
                    }
                }
            },
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            isError = isError,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            shape = shape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colours.surfaceContainerHigh,
                unfocusedContainerColor = colours.surfaceContainerHigh.copy(alpha = 0.72f),
                disabledContainerColor = colours.surfaceContainerHigh.copy(alpha = 0.4f),
                errorContainerColor = colours.errorContainer.copy(alpha = 0.4f),
                focusedBorderColor = colours.primary,
                unfocusedBorderColor = colours.outlineVariant,
                disabledBorderColor = colours.outlineVariant.copy(alpha = 0.5f),
                errorBorderColor = colours.error,
                focusedTextColor = colours.onSurface,
                unfocusedTextColor = colours.onSurface,
                disabledTextColor = colours.onSurface.copy(alpha = 0.55f),
                errorTextColor = colours.onErrorContainer,
                cursorColor = colours.primary,
            ),
        )
    }
}


/**
 * A password field drawn like the rest of the app.
 *
 * Compose deprecated [androidx.compose.ui.text.input.VisualTransformation] and points password
 * inputs at [BasicSecureTextField], which does its own masking and cannot be handed to
 * [BudgetField]'s OutlinedTextField. This puts that field inside the same shell — the label above,
 * the tonal well, the border that lights on focus and turns red on an error — so a passphrase or an
 * API key still looks like every other field in the app.
 */
@Composable
fun SecureBudgetField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    shape: Shape = MaterialTheme.shapes.small,
) {
    val colours = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    FieldShell(
        modifier = modifier,
        label = label,
        supportingText = supportingText,
        isError = isError,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(shape)
                .background(
                    when {
                        isError -> colours.errorContainer.copy(alpha = 0.4f)
                        focused -> colours.surfaceContainerHigh
                        else -> colours.surfaceContainerHigh.copy(alpha = 0.72f)
                    },
                )
                .border(
                    width = 1.dp,
                    color = when {
                        isError -> colours.error
                        focused -> colours.primary
                        else -> colours.outlineVariant
                    },
                    shape = shape,
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicSecureTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                textStyle = textStyle.copy(color = colours.onSurface),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                interactionSource = interaction,
                cursorBrush = SolidColor(colours.primary),
                // The default reveals the last character typed for a moment; a passphrase should
                // never appear on screen, which is what the old masked field guaranteed.
                textObfuscationMode = TextObfuscationMode.Hidden,
            )
        }
    }
}

/**
 * A folding section of a form. The forms in this app are long — a night has earnings, tips, spending,
 * miles and hours — so each group folds shut behind a header that still says what is inside it: the
 * lime title, a one-line summary of the values in it, and a chevron that turns as it opens.
 *
 * A section holding a problem opens itself: a folded field with an error in it would leave Save
 * disabled with nothing on screen to fix, so [error] both colours the title and unfolds the group.
 */
@Composable
fun FormSection(
    title: String,
    summary: String? = null,
    note: String? = null,
    error: Boolean = false,
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    LaunchedEffect(error) { if (error) expanded = true }
    val expandedLabel = stringResource(R.string.ui_components_expanded)
    val collapsedLabel = stringResource(R.string.ui_components_collapsed)
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "sectionChevron",
    )
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics {
                    stateDescription = if (expanded) expandedLabel else collapsedLabel
                }
                .heightIn(min = 48.dp)
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (error) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
                if (summary != null) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (error) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = if (expanded) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = chevron },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        ) {
            Column(
                modifier = Modifier.padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (note != null) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                content()
            }
        }
    }
}

@Composable
fun EditableMoneyField(
    label: String,
    cents: Long,
    onCommit: (Long) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    var text by remember { mutableStateOf(Money.plain(cents)) }
    var lastObserved by remember { mutableStateOf(cents) }
    val parsed = Money.parseToCents(text)
    val invalid = parsed == null && text.isNotBlank()

    LaunchedEffect(cents) {
        if (cents != lastObserved) {
            text = Money.plain(cents)
            lastObserved = cents
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        BudgetField(
            value = text,
            onValueChange = { text = it },
            label = { Text(label) },
            prefix = { Text("$") },
            singleLine = true,
            isError = invalid,
            enabled = enabled,
            textStyle = MaterialTheme.typography.titleMedium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            supportingText = when {
                invalid -> { { Text(stringResource(R.string.ui_components_use_a_number_like_12)) } }
                parsed != null && parsed != cents -> { { Text(Money.format(parsed)) } }
                supporting != null -> { { Text(supporting) } }
                else -> null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (parsed != null && parsed != cents) {
            TextButton(onClick = { onCommit(parsed) }, enabled = enabled) {
                Text(com.steven.nightlybudget.domain.DomainText.t("Save amount", "Guardar importe"))
            }
        }
    }
}

/**
 * A field that opens something instead of taking typing — a date, a start time. It is drawn to match
 * [BudgetField] exactly: the same label above, the same tonal well and hairline, the same height, so
 * a form of typed fields and picked fields reads as one grid rather than buttons mixed into inputs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FieldButton(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    onClear: (() -> Unit)? = null,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector? = Icons.Filled.KeyboardArrowDown,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 5.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = onClick,
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (trailingIcon != null) {
                        Icon(
                            imageVector = trailingIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            if (onClear != null) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.ui_components_clear)) }
            }
        }
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerRow(
    label: String,
    date: LocalDate?,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    allowClear: Boolean = false,
    onClear: (() -> Unit)? = null,
    supporting: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    FieldButton(
        label = label,
        value = if (date == null) stringResource(R.string.ui_components_not_set)
        else Dates.withYear(date),
        onClick = { open = true },
        supporting = supporting,
        onClear = if (allowClear) onClear else null,
        modifier = modifier,
    )

    if (open) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = (date ?: LocalDate.now()).toUtcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let { onDateSelected(it.toLocalDateUtc()) }
                        open = false
                    },
                ) { Text(stringResource(R.string.ui_components_ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.ui_backupbalancecard_cancel)) } },
        ) {
            DatePicker(state = picker)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountChips(
    selected: Account,
    onSelect: (Account) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    accounts: List<Account> = Account.entries,
) {
    val labelText = label ?: stringResource(R.string.ui_components_paid_from)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { account ->
                FilterChip(
                    selected = account == selected,
                    onClick = { onSelect(account) },
                    label = { Text(account.displayLabel) },
                )
            }
        }
    }
}

@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * A panel whose body folds away behind its title.
 *
 * The pad has three jobs on it and only one of them is running at a time, so stacking every field
 * on top of every other made a driver scroll past two forms to reach the one they wanted. The
 * header always stays: its title and one line of summary say what the section is for and what it
 * holds, and the chevron says whether there is more behind it. Expanding is announced to a screen
 * reader as a state, not left to the arrow alone.
 */
@Composable
fun ExpandablePanel(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    /**
     * When true, unfolds the panel. A deep link into a tab keeps its saved scroll and fold-out
     * state, so a one-shot request has to open the panel even when an earlier visit left it shut.
     */
    expandRequest: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    LaunchedEffect(expandRequest) { if (expandRequest) expanded = true }
    val expandedLabel = stringResource(R.string.ui_components_expanded)
    val collapsedLabel = stringResource(R.string.ui_components_collapsed)
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "panelChevron",
    )

    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics {
                        stateDescription = if (expanded) expandedLabel else collapsedLabel
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    if (summary != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = chevron },
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
            ) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                    content()
                }
            }
        }
    }
}

/**
 * The platform picker as the theme draws it: a read-only field that opens a menu, instead of a row
 * of chips that grew to two lines the moment a third gig app was switched on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformDropdown(
    selected: Account,
    onSelect: (Account) -> Unit,
    platforms: List<Account>,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
) {
    val labelText = label ?: stringResource(R.string.ui_components_gig_app)
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = modifier.fillMaxWidth(),
    ) {
        // The same field as every other input, so the picker sits in the form rather than beside it.
        BudgetField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(labelText) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
        ) {
            platforms.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.displayLabel) },
                    onClick = {
                        onSelect(account)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * The system's own press ticks, for the handful of taps that change state rather than navigate.
 *
 * Material asks for haptics where a control flips something — a clock started, a night ended, a tab
 * placed — and nowhere else, so scrolling, typing and ordinary button presses stay silent. The
 * types are the platform's (segment tick, toggle on, toggle off), which means each phone plays the
 * tick it uses everywhere else, and the phone's touch-feedback setting can switch them off.
 */
class Taps internal constructor(
    private val haptics: androidx.compose.ui.hapticfeedback.HapticFeedback,
) {
    /** A selection landed: the bottom bar's tab. */
    fun place() = haptics.performHapticFeedback(
        androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick,
    )

    /** Something started: the shift clock, the break clock. */
    fun on() = haptics.performHapticFeedback(
        androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn,
    )

    /** Something stopped: the night, a break resumed. */
    fun off() = haptics.performHapticFeedback(
        androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff,
    )
}

@Composable
fun rememberTaps(): Taps {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    return androidx.compose.runtime.remember(haptics) { Taps(haptics) }
}
