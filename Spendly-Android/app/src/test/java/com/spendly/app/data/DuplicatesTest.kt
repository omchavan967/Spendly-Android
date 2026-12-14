package com.spendly.app.data

import com.spendly.core.ParsedTransaction
import com.spendly.core.PaymentMethod
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionSource
import com.spendly.core.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.YearMonth

class DuplicatesTest {
    private val t0 = LocalDateTime.of(2026, 12, 5, 13, 10)

    private fun tx(
        id: String,
        amount: String = "450.00",
        at: LocalDateTime = t0,
        merchant: String? = "Zomato",
        account: String? = "1234",
        ref: String? = null,
        raw: String? = null,
        source: TransactionSource = TransactionSource.SMS,
        type: TransactionType = TransactionType.EXPENSE,
        category: SpendingCategory = SpendingCategory.FOOD_DINING,
        createdAt: Long = 0
    ) = TransactionRecord(
        id = id, amount = BigDecimal(amount), type = type, merchant = merchant, accountLastFour = account, referenceNumber = ref,
        date = at, rawText = raw ?: "Bank SMS for $id", source = source, category = category, createdAt = createdAt
    )

    private fun clean(vararg records: TransactionRecord) = Duplicates.cleanup(AppData(transactions = records.toList()))

    // region confirmed duplicates are removed

    @Test fun sameReferenceIsOneTransaction() {
        val r = clean(tx("a", ref = "431812345678", createdAt = 1), tx("b", ref = "431812345678", at = t0.plusHours(3), merchant = "ZOMATO LTD", account = null, createdAt = 2))
        assertEquals(listOf("a"), r.data.transactions.map { it.id })
        assertEquals(1, r.groups)
    }

    @Test fun sameMessageImportedTwiceIsRemoved() {
        val raw = "Rs 450 debited from A/c XX1234 at ZOMATO"
        val r = clean(tx("a", raw = raw, createdAt = 1), tx("b", raw = raw, createdAt = 2), tx("c", raw = raw, createdAt = 3))
        assertEquals(listOf("a"), r.data.transactions.map { it.id })
        assertEquals(2, r.removed.size)
    }

    @Test fun bankSmsAndUpiAppSmsForOnePaymentAreMerged() {
        val bank = tx("bank", merchant = "Zomato", account = "1234", raw = "Rs 450 debited from A/c XX1234 at ZOMATO", createdAt = 1)
        val app = tx("app", at = t0.plusMinutes(1), merchant = "Zomato", account = null, ref = "431812345678",
            raw = "You paid Rs 450 to Zomato via PhonePe. UPI Ref 431812345678", createdAt = 2)
        val r = clean(bank, app)
        assertEquals(1, r.data.transactions.size)
        val kept = r.data.transactions.single()
        assertEquals("bank", kept.id)
        assertEquals("431812345678", kept.referenceNumber) // detail from the copy is kept
    }

    @Test fun keepsOriginalsCategoryNameAndNotesAndRelinks() {
        val original = tx("orig", merchant = "Feroz Chicken Shop", category = SpendingCategory.GROCERIES, ref = "R123456789", createdAt = 1)
            .copy(notes = "weekly", paymentMethod = PaymentMethod.UPI)
        val copy = tx("copy", merchant = "Shaikh Feroz CH", category = SpendingCategory.OTHER, ref = "R123456789", createdAt = 2)
        val refund = tx("refund", type = TransactionType.REFUND, amount = "450.00", at = t0.plusDays(2), merchant = null, account = null, createdAt = 3)
            .copy(linkedTransactionId = "copy")
        val r = clean(original, copy, refund)
        val kept = r.data.transaction("orig")!!
        assertEquals("Feroz Chicken Shop", kept.merchant)
        assertEquals(SpendingCategory.GROCERIES, kept.category)
        assertEquals("weekly", kept.notes)
        assertEquals(PaymentMethod.UPI, kept.paymentMethod)
        assertEquals("orig", r.data.transaction("refund")!!.linkedTransactionId)
    }

    @Test fun csvRowSameDayAsSmsIsMerged() {
        val sms = tx("sms", merchant = "BigBasket", amount = "2140.00", createdAt = 1)
        val csv = tx("csv", merchant = "BigBasket", amount = "2140.00", at = t0.toLocalDate().atTime(12, 0), account = null,
            source = TransactionSource.CSV, createdAt = 2)
        assertEquals(listOf("sms"), clean(sms, csv).data.transactions.map { it.id })
    }

    @Test fun manualEntryOfAnSmsPaymentIsMerged() {
        val sms = tx("sms", createdAt = 1)
        val manual = tx("manual", at = t0.plusMinutes(3), merchant = "zomato", account = null, source = TransactionSource.MANUAL, createdAt = 2)
        assertEquals(listOf("sms"), clean(sms, manual).data.transactions.map { it.id })
    }

    // endregion

    // region legitimate transactions are never deleted

    @Test fun sameAmountAloneIsNotADuplicate() {
        val r = clean(
            tx("a", merchant = "Zomato", createdAt = 1),
            tx("b", merchant = "Uber", at = t0.plusMinutes(2), createdAt = 2),         // different merchant
            tx("c", merchant = "Zomato", at = t0.plusDays(3), createdAt = 3),          // different day
            tx("d", merchant = "Zomato", account = "9999", createdAt = 4),              // different account
            tx("e", merchant = "Zomato", ref = "X11111111", createdAt = 5),             // different reference than f
            tx("f", merchant = "Zomato", ref = "X22222222", at = t0.plusMinutes(1), createdAt = 6)
        )
        assertTrue(r.removed.isEmpty())
        assertEquals(6, r.data.transactions.size)
    }

    @Test fun twoSeparateBankMessagesFromSameAccountAreKeptButFlagged() {
        // Two real ₹450 orders a minute apart: the bank sent two different debit SMS.
        val r = clean(
            tx("a", raw = "Rs 450 debited from A/c XX1234 at ZOMATO order 1", createdAt = 1),
            tx("b", at = t0.plusMinutes(1), raw = "Rs 450 debited from A/c XX1234 at ZOMATO order 2", createdAt = 2)
        )
        assertTrue(r.removed.isEmpty())
        assertEquals(1, r.flagged)
        assertTrue(r.data.transaction("b")!!.isPossibleDuplicate)
    }

    @Test fun transferLegsAndRefundsAreNotDuplicates() {
        val out = tx("out", type = TransactionType.TRANSFER, amount = "20000.00", merchant = null, account = "1234", createdAt = 1).copy(linkedTransactionId = "in")
        val inLeg = tx("in", type = TransactionType.TRANSFER, amount = "20000.00", merchant = null, account = "5678", createdAt = 2).copy(linkedTransactionId = "out")
        val buy = tx("buy", amount = "1299.00", merchant = "Amazon", createdAt = 3)
        val refund = tx("refund", amount = "1299.00", merchant = "Amazon", type = TransactionType.REFUND, at = t0.plusMinutes(2), createdAt = 4)
        val r = clean(out, inLeg, buy, refund)
        assertTrue(r.removed.isEmpty())
        assertEquals(4, r.data.transactions.size)
    }

    @Test fun pairsTheUserKeptAreNotFlaggedAgain() {
        val r = clean(
            tx("a", raw = "msg 1", createdAt = 1),
            tx("b", at = t0.plusMinutes(1), raw = "msg 2", createdAt = 2).copy(keptAsUnique = true)
        )
        assertEquals(0, r.flagged)
        assertFalse(r.data.transaction("b")!!.isPossibleDuplicate)
    }

    // endregion

    @Test fun totalsAreCorrectAfterCleanup() {
        val raw = "Rs 450 debited from A/c XX1234 at ZOMATO"
        val r = clean(tx("a", raw = raw, createdAt = 1), tx("b", raw = raw, createdAt = 2), tx("c", amount = "100.00", merchant = "Uber", createdAt = 3))
        assertEquals(BigDecimal("550.00"), SpendingAnalytics(r.data.transactions).spent(YearMonth.of(2026, 12)))
    }

    // region prevention at save time

    private val now = LocalDateTime.of(2026, 12, 5, 18, 0)

    @Test fun upiAppMessageAfterBankMessageIsNotSavedAgain() {
        var data = Ledger.ingest(AppData(), "Rs 450.00 debited from A/c XX1234 on 05-12-2026 at ZOMATO", null, TransactionSource.SMS, true, t0, now).data
        val second = Ledger.ingest(data, "You paid Rs 450 to Zomato via PhonePe. UPI Ref 431812345678", null, TransactionSource.SMS, true, t0.plusMinutes(1), now)
        assertTrue(second.outcome is SaveOutcome.SkippedDuplicate)
        data = second.data
        assertEquals(1, data.transactions.size)
        assertEquals("431812345678", data.transactions.single().referenceNumber)
    }

    @Test fun manualSaveOfAnAlreadyLoggedPaymentIsSkipped() {
        val data = Ledger.ingest(AppData(), "Rs 450.00 debited from A/c XX1234 on 05-12-2026 at ZOMATO", null, TransactionSource.SMS, true, t0, now).data
        val manual = ParsedTransaction(amount = BigDecimal("450.00"), type = TransactionType.EXPENSE, merchant = "Zomato", date = t0.plusMinutes(2), confidence = 1.0)
        val result = Ledger.save(data, manual, TransactionSource.MANUAL, reviewed = true, now = now)
        assertTrue(result.outcome is SaveOutcome.SkippedDuplicate)
    }

    @Test fun genuineSecondOrderIsSavedAndFlagged() {
        val data = Ledger.ingest(AppData(), "Rs 450.00 debited from A/c XX1234 on 05-12-2026 at ZOMATO", null, TransactionSource.SMS, true, t0, now).data
        val second = Ledger.ingest(data, "Rs 450.00 debited from A/c XX1234 on 05-12-2026 at ZOMATO. Order 2", null, TransactionSource.SMS, true, t0.plusMinutes(40), now)
        assertTrue(second.outcome is SaveOutcome.Inserted)
        assertTrue((second.outcome as SaveOutcome.Inserted).record.isPossibleDuplicate)
    }

    // endregion
}
