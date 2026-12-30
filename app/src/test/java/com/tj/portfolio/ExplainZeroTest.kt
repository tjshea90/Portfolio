package com.tj.portfolio

import com.tj.portfolio.data.Fundamentals
import com.tj.portfolio.data.MetricCatalog
import com.tj.portfolio.ui.Explain
import org.junit.Assert.assertFalse
import org.junit.Test

/** A stored 0 must not give "a price-to-book of Infinity" or a false new high (F27). */
class ExplainZeroTest {

    @Test fun `no explanation divides by a zero value`() {
        val allZero = MetricCatalog.keys.associateWith { 0.0 }
        val others = MetricCatalog.keys.associateWith { 5.0 }
        for (key in MetricCatalog.keys) {
            for (values in listOf(allZero, others + (key to 0.0))) {
                val read = Explain.of(key, Fundamentals("X", values = values), 320.0).read
                assertFalse("$key: $read", read.contains("Infinity") || read.contains("NaN") ||
                    read.contains("∞") || read.contains("new high"))
            }
        }
    }
}
