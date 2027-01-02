package com.steven.nightlybudget.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.R
import com.steven.nightlybudget.domain.Dates
import java.time.LocalDate

/** Optional first one-time bill, saved with the rest of setup. */
@Composable
fun SetupBillEditor(
    enabled: Boolean, onEnabled: (Boolean) -> Unit,
    name: String, onName: (String) -> Unit,
    amount: String, onAmount: (String) -> Unit,
    date: String, onDate: (String) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = enabled, onClick = { onEnabled(!enabled) },
            label = { Text(stringResource(R.string.gigbudget_setup_first_bill)) },
        )
        if (enabled) {
            BudgetField(value = name, onValueChange = onName, label = { Text(stringResource(R.string.gigbudget_setup_bill_name)) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            BudgetField(value = amount, onValueChange = onAmount, label = { Text(stringResource(R.string.gigbudget_setup_bill_amount)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            val selected = Dates.parse(date) ?: LocalDate.now()
            OutlinedButton(onClick = {
                DatePickerDialog(context, { _, year, month, day ->
                    onDate(LocalDate.of(year, month + 1, day).toString())
                }, selected.year, selected.monthValue - 1, selected.dayOfMonth).show()
            }) { Text(stringResource(R.string.gigbudget_setup_bill_due, Dates.short(selected))) }
        }
    }
}
