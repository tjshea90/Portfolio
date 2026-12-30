package com.tj.portfolio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.Db
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.autosaveDue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/** F3, F4, F5 of the 2026-12-30 work order: deletes, failed saves and the Downloads copy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BulkDeleteTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase(Db.DB_NAME)
        File(app.filesDir, "backups").deleteRecursively()
    }

    private fun buy(s: String) = Txn(type = TxnType.BUY, symbol = s, quantity = 1.0, price = 10.0,
        amount = -10.0, date = 1_756_900_000_000L)

    private fun await(what: String, done: () -> Boolean) {
        repeat(200) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out: $what")
    }

    @Test fun `a symbol and then the whole ledger go, and the toast says so`() {
        val seed = Db(app); seed.insertTxn(buy("AAPL")); seed.insertTxn(buy("AAPL")); seed.insertTxn(buy("MSFT")); seed.close()
        val vm = PortfolioViewModel(app)
        val db = Db(app)
        vm.deleteSymbol("aapl")
        await("delete") { vm.toast.value?.startsWith("Deleted AAPL (2 transactions)") == true }
        assertEquals(listOf("MSFT"), db.allTxns().map { it.symbol })
        vm.wipeTransactions()
        await("wipe") { vm.toast.value == "All transactions deleted" }
        assertEquals(0, db.txnCount())
        db.close()
    }

    @Test fun `when the snapshot cannot be written nothing is deleted`() {
        val seed = Db(app); seed.insertTxn(buy("AAPL")); seed.close()
        // A FILE where the snapshot folder should be: every write into it fails.
        val vm = PortfolioViewModel(app)
        File(app.filesDir, "backups").deleteRecursively()
        File(app.filesDir, "backups").writeText("not a folder")
        try {
            vm.deleteSymbol("AAPL")
            await("refusal") { vm.toast.value?.contains("nothing was deleted") == true }
            val db = Db(app); assertEquals(1, db.txnCount()); db.close()
        } finally { File(app.filesDir, "backups").delete() }
    }

    @Test fun `the Downloads copy is retried hourly after a failure, the private one stays daily`() {
        val h = 3_600_000L; val now = 1_000_000L * h
        assertEquals(true to true, autosaveDue(now, true, now, now, now))
        assertEquals("nothing ever saved", true to true, autosaveDue(now, false, 0, 0, 0))
        // the private one worked an hour ago, the Downloads one failed then
        assertEquals(false to true, autosaveDue(now, false, now - h, now - 30 * h, now - h))
        assertEquals("not twice within the hour", false to false, autosaveDue(now, false, now - h, now - 30 * h, now - h / 2))
        assertEquals(false to false, autosaveDue(now, false, now - h, now - h, now - h))
        assertEquals(true to true, autosaveDue(now, false, now - 24 * h, now - 24 * h, now - 24 * h))
    }
}
