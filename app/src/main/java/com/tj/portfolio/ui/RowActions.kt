package com.tj.portfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tj.portfolio.util.Fmt

/** A long-press action waiting to be handled. */
data class PendingAction(val symbol: String, val action: RowAction) {
    companion object {
        // So the three screens that own a `pending` flag can use rememberSaveable: without
        // it, a pending EDIT_POSITION/ADD_TXN survives a rotation but not a process death,
        // and the dialog it was about to open just never appears - no crash, no message.
        val Saver: Saver<PendingAction?, Any> = Saver(
            save = { it?.let { p -> listOf(p.symbol, p.action.name) } },
            restore = { saved ->
                @Suppress("UNCHECKED_CAST")
                (saved as? List<String>)?.takeIf { it.size == 2 }
                    ?.let { PendingAction(it[0], RowAction.valueOf(it[1])) }
            }
        )
    }
}

/**
 * Renders whatever dialog the long-press menu asked for. Shared by the Portfolio tab,
 * the Watchlist tab and the detail screen so the menu behaves identically everywhere.
 */
@Composable
fun RowActionHost(
    vm: PortfolioViewModel,
    state: UiState,
    pending: PendingAction?,
    onOpen: (String) -> Unit,
    onNews: (String) -> Unit,
    /** The delete was CONFIRMED (it runs in the background) - [onDone] also comes on a cancel. */
    onDeleting: () -> Unit = {},
    onDone: () -> Unit
) {
    if (pending == null) return
    val symbol = pending.symbol
    val row = state.rows.firstOrNull { it.symbol == symbol }

    when (pending.action) {
        // These three do their work and close immediately - there is no dialog to show.
        //
        // They used to run straight from the composable body, which meant navigating,
        // writing to the database and clearing the caller's state IN THE MIDDLE OF
        // COMPOSITION. Compose makes no promise about when or how often a composable body
        // runs, so that is a side effect on a schedule nobody controls: it can run twice,
        // and the state it writes can be read by the same composition pass that wrote it.
        // A LaunchedEffect keyed on the action runs it exactly once, after the frame.
        RowAction.OPEN -> LaunchedEffect(pending) { onOpen(symbol); onDone() }
        RowAction.NEWS -> LaunchedEffect(pending) { onNews(symbol); onDone() }

        // `row.watched`, NOT `row.watchOnly` (Round 66 audit, PUI-7). Reading `watchOnly`
        // here made the toggle one-way for a held-and-watched symbol: the branch always took
        // `addWatch`, which is a no-op write on a row already there, and then toasted that it
        // had been added. See [Row.watched].
        RowAction.WATCH_TOGGLE -> LaunchedEffect(pending) {
            if (row?.watched == true) {
                vm.removeWatch(symbol)
                vm.toast("$symbol removed from watchlist")
            } else {
                vm.addWatch(symbol)
                vm.toast("$symbol added to watchlist")
            }
            onDone()
        }

        RowAction.ADD_TXN -> TxnEditorDialog(
            presetSymbol = symbol,
            onDismiss = onDone,
            // Closes only once it saved: a failed write keeps the typed entry open (R2-7).
            onSave = { t -> if (vm.addTxnRecord(t, "${t.type} $symbol saved")) onDone() }
        )

        RowAction.EDIT_POSITION -> EditPositionDialog(vm, symbol, row, onDone)

        RowAction.DELETE -> ConfirmDialog(
            title = "Delete $symbol?",
            // Says everything it does (A-L10): the watchlist entry goes too, which it never
            // mentioned. And it CAN be undone now (A-L9) - a snapshot is taken first.
            message = "Removes every transaction for $symbol, any manual override, and " +
                "$symbol from your watchlist. Cash and realized P/L are recalculated. A " +
                "snapshot is saved first: until the next daily snapshot, Settings > Restore " +
                "the latest automatic snapshot puts it back.",
            confirmText = "Delete $symbol",
            onDismiss = onDone,
            onConfirm = {
                onDeleting()
                vm.deleteSymbol(symbol)   // works in the background and says how it ended
                onDone()
            }
        )
    }
}

/**
 * WHAT THE POSITION EDITOR PUTS IN ITS BOXES (Round 66 audit, PUI-1).
 *
 * Extracted for the same reason [TxnFields] was: these two strings decide what an untouched
 * Save writes to the ledger, and testing them through an `AlertDialog` in Robolectric is slow
 * enough here to be flaky. Pure functions, so the seeds can be checked directly.
 */
internal object PositionFields {

    /**
     * The share count, or "" when there is nothing to seed.
     *
     * [Fmt.exact], never [Fmt.shares]. `shares` is `#,##0.####`, which silently rounds a
     * fractional DRIP holding of 12.345678 to "12.3457" - and this box is saved back as an
     * override, so the display rounding would become the position.
     */
    fun shares(shares: Double): String =
        if (shares > 0) Fmt.exact(shares) else ""

    /**
     * The average cost, or "" when there is nothing to seed.
     *
     * [Fmt.exact], never [Fmt.priceBare]. `avgCost` is `costBasis / shares`, so it is
     * routinely a long decimal - 0.42355 from $1,270.65 over 3,000 shares - and `priceBare`
     * would seed "0.424", which saves as a $1.35 change to the cost basis.
     */
    fun cost(avgCost: Double): String =
        if (avgCost > 0) Fmt.exact(avgCost) else ""

    /**
     * Why Save must wait, or null. A TYPO IS NOT "BLANK" (F7): "12o" used to save as no value,
     * which cleared the override that was there.
     */
    fun problem(sharesText: String, seededShares: String, costText: String, seededCost: String): String? {
        fun bad(text: String, seed: String) =
            text.isNotBlank() && text.trim() != seed.trim() && (com.tj.portfolio.util.Fmt.number(text) ?: 0.0) <= 0.0
        return if (bad(sharesText, seededShares) || bad(costText, seededCost))
            "Enter a number above 0, or leave it blank" else null
    }

    /**
     * What Save should write as `(avgCost, shares)`, or null when nothing changed and nothing
     * should be written at all.
     *
     * ONLY A FIELD THE USER ACTUALLY EDITED BECOMES AN OVERRIDE (full-tests audit, 2026-09-22).
     * Both boxes are pre-filled with the position's current numbers, and Save used to write
     * both straight back - so opening this dialog and pressing Save without typing anything
     * pinned the share count, and `Ledger.applyOverride` then held it there against every
     * later BUY, SELL and SPLIT: sell the whole position next week and it still showed the
     * shares (and their market value, on top of the sale's cash). A box left exactly as it was
     * seeded keeps whatever the store already had for that field (usually nothing - the
     * calculated value); an edited box sets it; an emptied box clears it, as the dialog's own
     * text says.
     */
    fun toSave(
        sharesText: String, seededShares: String,
        costText: String, seededCost: String,
        existing: com.tj.portfolio.data.Override?
    ): Pair<Double?, Double?>? {
        val shares = if (sharesText.trim() == seededShares.trim()) existing?.shares
        else com.tj.portfolio.util.Fmt.number(sharesText)?.takeIf { it > 0 }
        val cost = if (costText.trim() == seededCost.trim()) existing?.avgCost
        else com.tj.portfolio.util.Fmt.number(costText)?.takeIf { it > 0 }
        if (shares == existing?.shares && cost == existing?.avgCost) return null
        return cost to shares
    }
}

/** Direct edit of the computed position: share count and average cost. */
@Composable
private fun EditPositionDialog(
    vm: PortfolioViewModel,
    symbol: String,
    row: Row?,
    onDone: () -> Unit
) {
    // keyed on the symbol: without it, opening the dialog for a second stock without the
    // host passing through null in between would show the first stock's numbers
    // ---- SEEDED WITH `Fmt.exact`, NOT A DISPLAY FORMATTER (Round 66 audit, PUI-1).
    //
    // THE BUG THIS FIXES. These two boxes are pre-filled with the position's current numbers
    // and saved straight back as an `Override`, so whatever rounding the seed applies becomes
    // a PERMANENT change to the ledger - written by pressing Save without typing anything.
    // `Fmt.shares` is `#,##0.####` and `Fmt.priceBare` gives two or three decimals, and
    // `avgCost` is `costBasis / shares`, which almost never lands that short: 3,000 shares
    // bought for $1,270.65 is an average of 0.42355, seeded as "0.424", and saving that writes
    // a cost basis of $1,272.00. A $1.35 change to the position, from an edit nobody made.
    //
    // This is the identical bug the transaction editor had and fixed in this same round -
    // `Fmt.exact` was written for it, and the KDoc at [Fmt.exact] tells the story. The other
    // editor that writes to the ledger was missed.
    // The seeds are kept too, so Save can tell an edited box from an untouched one - see
    // [PositionFields.toSave]. Saveable for the same reason the boxes are: after a process
    // death the comparison must still be against what was ORIGINALLY shown.
    val seededShares = rememberSaveable(symbol) { PositionFields.shares(row?.shares ?: 0.0) }
    val seededCost = rememberSaveable(symbol) { PositionFields.cost(row?.avgCost ?: 0.0) }
    var shares by rememberSaveable(symbol) { mutableStateOf(seededShares) }
    var cost by rememberSaveable(symbol) { mutableStateOf(seededCost) }
    val hasOverride = remember(symbol) { vm.overrideFor(symbol) != null }
    val problem = PositionFields.problem(shares, seededShares, cost, seededCost)

    AlertDialog(
        onDismissRequest = onDone,
        // ---- A TAP OUTSIDE MUST NOT THROW AWAY WHAT WAS TYPED.
        //
        // Material3's default `DialogProperties` dismisses on an outside tap, and this
        // dialog's dismiss path keeps nothing: everything entered is gone, with no
        // confirmation and no undo. Making the fields `rememberSaveable` protected them
        // against PROCESS DEATH; the far more likely loss is a mistap while entering a
        // trade. Back still dismisses, so there is always a deliberate way out.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Edit $symbol") },
        text = {
            Column {
                Text(
                    "These override what the transaction ledger worked out. Leave a field blank " +
                        "to go back to the calculated value.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = shares,
                    onValueChange = { shares = it },
                    label = { Text("Shares owned") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                OutlinedTextField(
                    value = cost,
                    onValueChange = { cost = it },
                    label = { Text("Average cost per share") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                if (problem != null) Text(
                    problem, style = MaterialTheme.typography.bodySmall, color = redText,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (hasOverride) {
                    Text(
                        "An override is currently active for $symbol.",
                        style = MaterialTheme.typography.bodySmall,
                        color = accentText,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = problem == null, onClick = {
                val change = PositionFields.toSave(shares, seededShares, cost, seededCost, vm.overrideFor(symbol))
                if (change == null) vm.toast("No changes")
                else {
                    vm.setOverride(symbol, change.first, change.second)
                    vm.toast("$symbol updated")
                }
                onDone()
            }) { Text("Save") }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (hasOverride) {
                    TextButton(onClick = {
                        vm.setOverride(symbol, null, null)
                        vm.toast("$symbol back to calculated values")
                        onDone()
                    }) { Text("Clear", color = redText) }
                }
                TextButton(onClick = onDone) { Text("Cancel") }
            }
        }
    )
}
