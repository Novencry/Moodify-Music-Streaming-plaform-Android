/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.moodify.player.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import com.moodify.player.R

@Composable
fun DefaultDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    buttons: (@Composable RowScope.() -> Unit)? = null,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    contentScrollable: Boolean = false,
    constrainContentHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .imePadding()
                    .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.heightIn(max = maxHeight),
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation,
            ) {
                Column(
                    modifier = modifier.padding(24.dp),
                ) {
                    val bodyModifier =
                        when {
                            contentScrollable ->
                                Modifier
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState())
                            constrainContentHeight -> Modifier.weight(1f, fill = false)
                            else -> Modifier
                        }

                    Column(
                        horizontalAlignment = horizontalAlignment,
                        modifier = bodyModifier,
                    ) {
                        if (icon != null) {
                            CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.iconContentColor) {
                                Box(
                                    Modifier.align(Alignment.CenterHorizontally),
                                ) {
                                    icon()
                                }
                            }

                            Spacer(Modifier.height(16.dp))
                        }
                        if (title != null) {
                            CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.titleContentColor) {
                                ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                                    Box(
                                        Modifier.align(if (icon == null) Alignment.Start else Alignment.CenterHorizontally),
                                    ) {
                                        title()
                                    }
                                }
                            }

                            Spacer(Modifier.height(16.dp))
                        }

                        content()
                    }

                    if (buttons != null) {
                        Spacer(Modifier.height(24.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth(),
                        ) flowRowScope@{
                            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                                ProvideTextStyle(
                                    value = MaterialTheme.typography.labelLarge,
                                ) {
                                    this@flowRowScope.buttons()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionPromptDialog(
    title: String? = null,
    titleBar: @Composable (RowScope.() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onReset: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .imePadding()
                    .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.heightIn(max = maxHeight),
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation,
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        // title
                        if (titleBar != null) {
                            Row {
                                titleBar()
                            }
                        } else if (title != null) {
                            Text(
                                text = title,
                                overflow = TextOverflow.Ellipsis,
                                maxLines = 1,
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Spacer(Modifier.height(16.dp))
                        }

                        content() // body
                    }

                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (onReset != null) {
                            Row(modifier = Modifier.weight(1f)) {
                                TextButton(
                                    onClick = { onReset() },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(stringResource(R.string.reset))
                                }
                            }
                        }

                        if (onCancel != null) {
                            TextButton(
                                onClick = { onCancel() },
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(stringResource(android.R.string.cancel))
                            }
                        }

                        TextButton(
                            onClick = { onConfirm() },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(stringResource(android.R.string.ok))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ListDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .imePadding()
                    .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.heightIn(max = maxHeight),
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = modifier.padding(vertical = 24.dp),
                ) {
                    LazyColumn(content = content)
                }
            }
        }
    }
}

@Composable
fun InfoLabel(text: String) =
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
        Icon(
            painter = painterResource(id = R.drawable.info),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.padding(4.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }

@Composable
fun TextFieldDialog(
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    initialTextFieldValue: TextFieldValue = TextFieldValue(), // legacy
    textFieldValue: String? = null,
    onTextFieldValueChange: ((String) -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    autoFocus: Boolean = true,
    enabled: Boolean = true,
    dismissOnDone: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 10,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    visualTransformation: VisualTransformation = VisualTransformation.None,
    isInputValid: (String) -> Boolean = { it.isNotEmpty() },
    onDone: (String) -> Unit = {},
    // new multi-field support
    textFields: List<Pair<String, TextFieldValue>>? = null,
    onTextFieldsChange: ((Int, TextFieldValue) -> Unit)? = null,
    onDoneMultiple: ((List<String>) -> Unit)? = null,
    onDismiss: () -> Unit,
    extraContent: (@Composable () -> Unit)? = null,
) {
    // The field is hoisted as TextFieldValue (not a plain String) so the
    // selection and IME composition produced by the keyboard survive every
    // keystroke instead of being rebuilt from scratch per character.
    // Reading the holder is confined to the field composable and to a
    // derived validity state, so typing only recomposes the field itself.
    val fieldState = remember { mutableStateOf(initialTextFieldValue) }
    val focusRequester = remember { FocusRequester() }

    val latestOnDone = rememberUpdatedState(onDone)
    val latestOnDoneMultiple = rememberUpdatedState(onDoneMultiple)
    val latestOnDismiss = rememberUpdatedState(onDismiss)
    val latestIsInputValid = rememberUpdatedState(isInputValid)
    val latestOnTextFieldValueChange = rememberUpdatedState(onTextFieldValueChange)
    val latestOnTextFieldsChange = rememberUpdatedState(onTextFieldsChange)
    val latestDismissOnDone = rememberUpdatedState(dismissOnDone)
    val latestEnabled = rememberUpdatedState(enabled)
    val latestTextFields = rememberUpdatedState(textFields)

    // Last text emitted to a controlled caller, so their echo of our own
    // keystroke is not mistaken for an external edit when syncing back.
    val lastEmittedText = remember { mutableStateOf<String?>(null) }

    val legacyValidityState = remember {
        derivedStateOf { latestIsInputValid.value(fieldState.value.text) }
    }
    val controlledValidityState = remember { mutableStateOf(true) }
    val multiValidityState = remember { mutableStateOf(true) }

    // Copy a controlled caller's value into the field only when it changed
    // externally, and keep the controlled/multi validity holders in sync.
    SideEffect {
        val external = textFieldValue
        if (external != null) {
            controlledValidityState.value = latestIsInputValid.value(external)
            if (external != lastEmittedText.value && external != fieldState.value.text) {
                fieldState.value = TextFieldValue(external, TextRange(external.length))
            }
        }
        textFields?.let { fields ->
            multiValidityState.value = fields.all { latestIsInputValid.value(it.second.text) }
        }
    }

    val validityState: State<Boolean> =
        when {
            textFields != null -> multiValidityState
            textFieldValue != null -> controlledValidityState
            else -> legacyValidityState
        }

    val textFieldColors = OutlinedTextFieldDefaults.colors()

    val singleFieldKeyboardActions = remember(enabled, dismissOnDone) {
        KeyboardActions(
            onDone = {
                if (latestEnabled.value && latestIsInputValid.value(fieldState.value.text)) {
                    latestOnDone.value(fieldState.value.text)
                    if (latestDismissOnDone.value) {
                        latestOnDismiss.value()
                    }
                }
            },
        )
    }
    val multiFieldKeyboardActions = remember(enabled, dismissOnDone) {
        KeyboardActions(
            onDone = {
                val fields = latestTextFields.value
                val callback = latestOnDoneMultiple.value
                if (
                    fields != null &&
                    callback != null &&
                    latestEnabled.value &&
                    fields.all { latestIsInputValid.value(it.second.text) }
                ) {
                    callback(fields.map { it.second.text })
                    if (latestDismissOnDone.value) {
                        latestOnDismiss.value()
                    }
                }
            },
        )
    }
    val emitSingleTextChange: (String) -> Unit = remember(latestOnTextFieldValueChange, lastEmittedText) {
        { text: String ->
            lastEmittedText.value = text
            latestOnTextFieldValueChange.value?.invoke(text)
        }
    }
    val emitMultiFieldChange: (Int, TextFieldValue) -> Unit = remember(latestOnTextFieldsChange) {
        { index: Int, newValue: TextFieldValue ->
            latestOnTextFieldsChange.value?.invoke(index, newValue)
        }
    }

    LaunchedEffect(Unit) {
        if (autoFocus) {
            // Focus on the first frame so the keyboard shows immediately;
            // fall back to the delayed retry if not attached yet.
            val focused =
                try {
                    withFrameNanos { focusRequester.requestFocus() }
                    true
                } catch (_: IllegalStateException) {
                    false
                }
            if (!focused) {
                delay(300)
                runCatching { focusRequester.requestFocus() }
            }
        }
    }

    DefaultDialog(
        onDismiss = onDismiss,
        modifier = modifier,
        icon = icon,
        title = title,
        contentScrollable = true,
        buttons = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(android.R.string.cancel))
            }

            TextFieldDialogOkButton(
                enabled = enabled,
                validityState = validityState,
                onClick = {
                    val fields = latestTextFields.value
                    val multipleCallback = latestOnDoneMultiple.value
                    if (fields != null && multipleCallback != null) {
                        multipleCallback(fields.map { it.second.text })
                    } else {
                        latestOnDone.value(fieldState.value.text)
                    }
                    if (latestDismissOnDone.value) {
                        latestOnDismiss.value()
                    }
                },
            )
        },
    ) {
        Column {
            if (textFields != null) {
                TextFieldDialogMultiFields(
                    textFields = textFields,
                    enabled = enabled,
                    singleLine = singleLine,
                    maxLines = maxLines,
                    keyboardOptions = keyboardOptions,
                    visualTransformation = visualTransformation,
                    colors = textFieldColors,
                    keyboardActions = multiFieldKeyboardActions,
                    focusRequester = focusRequester,
                    onTextFieldsChange = emitMultiFieldChange,
                )
            } else {
                TextFieldDialogSingleField(
                    fieldState = fieldState,
                    placeholder = placeholder,
                    enabled = enabled,
                    singleLine = singleLine,
                    maxLines = maxLines,
                    keyboardOptions = keyboardOptions,
                    visualTransformation = visualTransformation,
                    colors = textFieldColors,
                    keyboardActions = singleFieldKeyboardActions,
                    focusRequester = focusRequester,
                    onTextChange = emitSingleTextChange,
                )
            }

            extraContent?.invoke()
        }
    }
}

@Composable
private fun TextFieldDialogOkButton(
    enabled: Boolean,
    validityState: State<Boolean>,
    onClick: () -> Unit,
) {
    val isValid by validityState
    TextButton(
        enabled = enabled && isValid,
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
    ) {
        Text(text = stringResource(android.R.string.ok))
    }
}

@Composable
private fun TextFieldDialogSingleField(
    fieldState: MutableState<TextFieldValue>,
    placeholder: (@Composable () -> Unit)?,
    enabled: Boolean,
    singleLine: Boolean,
    maxLines: Int,
    keyboardOptions: KeyboardOptions,
    visualTransformation: VisualTransformation,
    colors: TextFieldColors,
    keyboardActions: KeyboardActions,
    focusRequester: FocusRequester,
    onTextChange: (String) -> Unit,
) {
    TextField(
        value = fieldState.value,
        onValueChange = { newValue ->
            fieldState.value = newValue
            onTextChange(newValue.text)
        },
        placeholder = placeholder,
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        colors = colors,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        keyboardActions = keyboardActions,
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                // Bound the measured height so the surrounding scrollable
                // dialog column does not re-measure the full text unbounded
                // on every keystroke; the field scrolls internally instead.
                .then(if (singleLine) Modifier else Modifier.heightIn(max = 320.dp)),
    )
}

@Composable
private fun TextFieldDialogMultiFields(
    textFields: List<Pair<String, TextFieldValue>>,
    enabled: Boolean,
    singleLine: Boolean,
    maxLines: Int,
    keyboardOptions: KeyboardOptions,
    visualTransformation: VisualTransformation,
    colors: TextFieldColors,
    keyboardActions: KeyboardActions,
    focusRequester: FocusRequester,
    onTextFieldsChange: (Int, TextFieldValue) -> Unit,
) {
    textFields.forEachIndexed { index, (label, value) ->
        TextField(
            value = value,
            onValueChange = { onTextFieldsChange(index, it) },
            placeholder = { Text(label) },
            enabled = enabled,
            singleLine = singleLine,
            maxLines = maxLines,
            colors = colors,
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            keyboardActions = keyboardActions,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .then(if (index == 0) Modifier.focusRequester(focusRequester) else Modifier),
        )
    }
}

@Composable
fun EditPlaylistDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (name: String) -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current

    var nameField by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialName, TextRange(initialName.length)))
    }

    val canSave by remember {
        derivedStateOf { nameField.text.isNotBlank() }
    }

    DefaultDialog(
        onDismiss = onDismiss,
        icon = { Icon(painter = painterResource(R.drawable.edit), contentDescription = null) },
        title = { Text(text = stringResource(R.string.edit_playlist)) },
        contentScrollable = true,
        buttons = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(android.R.string.cancel))
            }
            TextButton(
                enabled = canSave,
                onClick = {
                    keyboardController?.hide()
                    onSave(nameField.text.trim())
                    onDismiss()
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(text = stringResource(R.string.save))
            }
        },
    ) {
        TextField(
            value = nameField,
            onValueChange = { nameField = it },
            placeholder = { Text(text = stringResource(R.string.playlist_name)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions =
                KeyboardActions(
                    onDone = {
                        if (!canSave) return@KeyboardActions
                        keyboardController?.hide()
                        onSave(nameField.text.trim())
                        onDismiss()
                    },
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
