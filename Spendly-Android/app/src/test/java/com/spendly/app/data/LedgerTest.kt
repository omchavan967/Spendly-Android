package com.spendly.app.data

import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionSource
import com.spendly.core.TransactionStatus
import com.spendly.core.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

class LedgerTest {
    private val now = LocalDateTime.of(2026, 11, 24, 10, 0)

    private fun ingest(data: AppData, text: String, source: TransactionSource = TransactionSource.SMS, time: LocalDateTime? = null) =
        Ledger.ingest(data, text, null, source, strict = true, messageTime = time, now = now)

    @Test fun insertsAndDiscoversAccount() {
        val result = ingest(AppData(), "Your HDFC Bank A/c XX1234 has been debited by Rs. 1,299.00 on 21-11-2026 at AMAZON.")
        assertTrue(result.outcome is SaveOutcome.Inserted)
        assertEquals(1, result.data.transactions.size)
        assertEquals("1234", result.data.accounts.single().lastFour)
        assertEquals("HDFC Bank", result.data.accounts.single().bankName)
    }

    @Test fun sameMessageTwiceIsSkipped() {
        val text = "UPI txn of Rs 350 to ZOMATO successful on 20-11-2026. UPI Ref 412345678901"
        val first = ingest(AppData(), text)
        val second = ingest(first.data, text)
        assertTrue(second.outcome is SaveOutcome.SkippedDuplicate)
        assertEquals(1, second.data.transactions.size)
    }

    @Test fun twoDifferentSameAmountOrdersAreKeptButFlagged() {
        val first = ingest(AppData(), "Rs 450 debited from A/c XX1234 at SWIGGY on 20-11-2026", time = now.minusDays(4).withHour(13))
        val second = ingest(first.data, "Rs 450 debited from A/c XX1234 at SWIGGY on 20-11-2026 (order 2)", time = now.minusDays(4).withHour(20))
        assertTrue(second.outcome is SaveOutcome.Inserted)
        assertTrue((second.outcome as SaveOutcome.Inserted).record.isPossibleDuplicate)
        assertEquals(1, second.data.reviewQueue.size)
    }

    @Test fun csvRowMatchingAnSmsIsSkipped() {
        val sms = ingest(AppData(), "Rs 2,140 debited from A/c XX1234 at BIGBASKET on 18-11-2026")
        val csv = com.spendly.core.ParsedTransaction(
            amount = BigDecimal("2140.00"), type = TransactionType.EXPENSE, merchant = "BigBasket",
            date = LocalDateTime.of(2026, 11, 18, 0, 0), confidence = 0.92
        )
        val result = Ledger.save(sms.data, csv, TransactionSource.CSV, reviewed = false, now = now)
        assertTrue(result.outcome is SaveOutcome.SkippedDuplicate)
    }

    @Test fun otpIsIgnored() {
        val result = ingest(AppData(), "123456 is your OTP for txn of Rs 2,000 at AMAZON. Do not share it with anyone.")
        assertTrue(result.outcome is SaveOutcome.Ignored)
        assertTrue(result.data.transactions.isEmpty())
    }

    @Test fun refundLinksToOriginalPurchase() {
        val purchase = ingest(AppData(), "Rs 1,299 debited from A/c XX1234 at AMAZON on 10-11-2026")
        val refund = ingest(purchase.data, "₹1,299 refunded by AMAZON to your A/c XX1234 on 15-11-2026")
        val original = refund.data.transactions.first { it.type == TransactionType.EXPENSE }
        val credit = refund.data.transactions.first { it.type == TransactionType.REFUND }
        assertEquals(TransactionStatus.REFUNDED, original.status)
        assertEquals(credit.id, original.linkedTransactionId)
        assertEquals(original.id, credit.linkedTransactionId)
        assertEquals(SpendingCategory.SHOPPING, credit.category)
        // Purchase and refund cancel out in spending.
        assertEquals(0, SpendingAnalytics(refund.data.transactions).spent(java.time.YearMonth.of(2026, 11)).signum())
    }

    @Test fun reversalUpdatesOriginal() {
        val purchase = ingest(AppData(), "Rs 650 debited from A/c XX1234 at UBER on 11-11-2026")
        val reversal = ingest(purchase.data, "Txn of Rs 650 at UBER on A/c XX1234 on 11-11-2026 has been reversed")
        assertTrue(reversal.outcome is SaveOutcome.UpdatedExisting)
        assertEquals(1, reversal.data.transactions.size)
        assertEquals(TransactionStatus.REVERSED, reversal.data.transactions.single().status)
    }

    @Test fun failedPaymentDoesNotCount() {
        val result = ingest(AppData(), "Your transaction of Rs 1,200 at MYNTRA on 20-11-2026 has failed.")
        assertEquals(TransactionStatus.FAILED, result.data.transactions.single().status)
        assertEquals(0, SpendingAnalytics(result.data.transactions).spent(java.time.YearMonth.of(2026, 11)).signum())
    }

    @Test fun transferBetweenOwnAccountsIsPaired() {
        val out = ingest(AppData(), "Rs 20,000 debited from HDFC Bank A/c XX1234 on 10-11-2026 via IMPS")
        val inc = ingest(out.data, "Rs 20,000 credited to SBI A/c XX5678 on 10-11-2026 via IMPS")
        assertTrue(inc.data.transactions.all { it.type == TransactionType.TRANSFER })
        val analytics = SpendingAnalytics(inc.data.transactions)
        assertEquals(0, analytics.spent(java.time.YearMonth.of(2026, 11)).signum())
        assertEquals(0, analytics.income(java.time.YearMonth.of(2026, 11)).signum())
    }

    @Test fun rememberedCategoryAppliesToFutureAndPast() {
        val first = ingest(AppData(), "Rs 499 debited from A/c XX1234 at AMAZON on 01-11-2026")
        val second = ingest(first.data, "Rs 899 debited from A/c XX1234 at AMAZON on 05-11-2026")
        val id = second.data.transactions.first().id
        val changed = Ledger.changeCategory(second.data, id, SpendingCategory.HOUSEHOLD, keyword = "Amazon", applyToExisting = true)
        assertTrue(changed.transactions.all { it.category == SpendingCategory.HOUSEHOLD })
        val third = ingest(changed, "Rs 299 debited from A/c XX1234 at AMZN Mktp on 20-11-2026")
        assertEquals(SpendingCategory.HOUSEHOLD, third.data.transactions.last().category)
    }

    @Test fun keywordRuleMatchesMessageTextAndPersonPayments() {
        // UPI payments to a person: the keyword appears only in the VPA / message text.
        var data = ingest(AppData(), "Rs 5,000 sent from A/c XX1234 to VPA rahulsharma@okicici on 01-11-2026. UPI Ref 431234567890").data
        val id = data.transactions.single().id
        assertEquals("rahulsharma", Ledger.suggestedKeyword(data.transactions.single()).lowercase())
        data = Ledger.changeCategory(data, id, SpendingCategory.RENT, keyword = "rahulsharma", applyToExisting = true)
        assertEquals(SpendingCategory.RENT, data.transactions.single().category)
        val next = ingest(data, "Rs 5,000 sent from A/c XX1234 to VPA rahulsharma@okicici on 01-12-2026. UPI Ref 439999999999").data
        assertTrue(next.transactions.all { it.category == SpendingCategory.RENT })
    }

    @Test fun ruleBeatsBuiltInMerchantCategoryAndLongestKeywordWins() {
        var data = Ledger.addRule(AppData(), "swiggy", SpendingCategory.FOOD_DINING, applyToExisting = false)
        data = Ledger.addRule(data, "Swiggy Instamart", SpendingCategory.GROCERIES, applyToExisting = false)
        data = Ledger.addRule(data, "netflix", SpendingCategory.SUBSCRIPTIONS, applyToExisting = false)
        data = ingest(data, "Rs 640 debited from A/c XX1234 at SWIGGY INSTAMART on 10-11-2026").data
        data = ingest(data, "Your card XX1234 was charged INR 649 by NETFLIX on 03-11-2026").data
        assertEquals(SpendingCategory.GROCERIES, data.transactions[0].category)
        assertEquals(SpendingCategory.SUBSCRIPTIONS, data.transactions[1].category)
    }

    @Test fun spendingRuleDoesNotRelabelIncomeAndShortKeywordsAreRejected() {
        var data = Ledger.addRule(AppData(), "acme", SpendingCategory.SHOPPING, applyToExisting = false)
        data = ingest(data, "INR 25,000 credited to A/c XX1234 on 20-11-2026 by NEFT from ACME CORP").data
        assertEquals(SpendingCategory.OTHER_INCOME, data.transactions.single().category)
        assertEquals(data, Ledger.addRule(data, "to", SpendingCategory.RENT, applyToExisting = true))
    }

    @Test fun smsTimestampIsUsedWhenBodyHasOnlyADate() {
        val time = LocalDateTime.of(2026, 11, 21, 19, 42)
        val result = ingest(AppData(), "Rs 300 debited from A/c XX1234 at UBER on 21-11-2026", time = time)
        assertEquals(time, result.data.transactions.single().date)
    }

    @Test fun deletingRefundRestoresOriginal() {
        val purchase = ingest(AppData(), "Rs 1,299 debited from A/c XX1234 at AMAZON on 10-11-2026")
        val refund = ingest(purchase.data, "₹1,299 refunded by AMAZON to your A/c XX1234 on 15-11-2026")
        val refundId = refund.data.transactions.first { it.type == TransactionType.REFUND }.id
        val after = Ledger.delete(refund.data, refundId)
        assertEquals(TransactionStatus.SUCCESSFUL, after.transactions.single().status)
        assertEquals(null, after.transactions.single().linkedTransactionId)
    }

    @Test fun budgetAlertsFireOncePerThreshold() {
        var data = AppData(budgets = listOf(Budget(limit = BigDecimal("1000"))))
        data = ingest(data, "Rs 850 debited from A/c XX1234 at AMAZON on 20-11-2026").data
        val today = LocalDate.of(2026, 11, 24)
        val (afterFirst, alerts) = BudgetAlerts.evaluate(data, today)
        assertEquals(listOf(80), alerts.map { it.threshold })
        val (_, again) = BudgetAlerts.evaluate(afterFirst, today)
        assertTrue(again.isEmpty())
        val more = ingest(afterFirst, "Rs 300 debited from A/c XX1234 at SWIGGY on 21-11-2026").data
        assertEquals(listOf(100), BudgetAlerts.evaluate(more, today).second.map { it.threshold })
    }

    @Test fun recurringSubscriptionIsFlagged() {
        var data = AppData()
        for (month in 8..11) data = ingest(data, "Your card XX1234 was charged INR 649 by NETFLIX on 03-$month-2026").data
        data = Ledger.refreshRecurringFlags(data)
        assertTrue(data.transactions.all { it.isRecurring })
        assertFalse(Ledger.recurringPatterns(data).isEmpty())
    }

    @Test fun upgradeRemovesSavedRemindersAndFixesBoilerplateNames() {
        val reminder = TransactionRecord(
            amount = BigDecimal("2238.00"), type = TransactionType.EXPENSE, merchant = "Airtel", category = SpendingCategory.BILLS_UTILITIES,
            date = now, source = TransactionSource.SMS,
            rawText = "Airtel Mobile bill reminder: Bill of Rs. 2238 for your Airtel Mobile 9673362999 is due on 28-NOV-26. Please ignore if already paid."
        )
        val badName = TransactionRecord(
            amount = BigDecimal("5000.00"), type = TransactionType.EXPENSE, merchant = "Dispute Call 18002662 Or SMS Block 692", date = now,
            source = TransactionSource.SMS,
            rawText = "ICICI Bank Acc XX692 debited Rs. 5,000.00 on 23-Nov-26 InfoACH*INDIAN CL.Avl Bal Rs. 8,444.19.To dispute call 18002662 or SMS BLOCK 692 to 9215676766"
        )
        val manual = TransactionRecord(amount = BigDecimal("50.00"), type = TransactionType.EXPENSE, merchant = "Chai", date = now, source = TransactionSource.MANUAL)
        val userNamed = badName.copy(id = "kept", merchant = "My SIP")
        val result = Ledger.reprocess(AppData(transactions = listOf(reminder, badName, manual, userNamed)))
        assertEquals(1, result.removed)
        assertEquals(1, result.renamed)
        assertEquals(listOf("Indian CL", "Chai", "My SIP"), result.data.transactions.map { it.merchant })
    }

    @Test fun renamingMerchantAndCategoryAppliesToPastAndFuture() {
        val icici = { day: Int -> "ICICI Bank Acct XX692 debited for Rs 92.00 on $day-Nov-26; SHAIKH FEROZ CH credited. UPI:6318072171$day. Call 18002662 for dispute." }
        var data = ingest(AppData(), icici(10)).data
        data = ingest(data, icici(12)).data
        val first = data.transactions.first()
        assertEquals("Shaikh Feroz CH", first.merchant)

        // The user edits one transaction: new name + new category, with both "apply everywhere" options on.
        val edited = first.copy(merchant = "Feroz Chicken Shop", category = SpendingCategory.GROCERIES)
        data = Ledger.applyEdit(data, edited, renameFrom = "Shaikh Feroz CH", ruleKeyword = "Feroz Chicken Shop")
        assertTrue(data.transactions.all { it.merchant == "Feroz Chicken Shop" && it.category == SpendingCategory.GROCERIES })

        // A new SMS from the same payee arrives later.
        val next = ingest(data, icici(20))
        val added = (next.outcome as SaveOutcome.Inserted).record
        assertEquals("Feroz Chicken Shop", added.merchant)
        assertEquals(SpendingCategory.GROCERIES, added.category)
    }

    @Test fun renameChainsAndWorksForPaymentsWithoutDetectedName() {
        var data = Ledger.renameMerchant(AppData(), "Amazon", "Amazon India")
        data = Ledger.renameMerchant(data, "Amazon India", "Amazon Shopping")
        assertEquals("Amazon Shopping", data.merchantAliases["amazon"])
        val r = ingest(data, "Rs 499 debited from A/c XX1234 at AMZN Mktp on 05-11-2026")
        assertEquals("Amazon Shopping", (r.outcome as SaveOutcome.Inserted).record.merchant)

        // No merchant detected, only a keyword in the text: rename by keyword.
        var p2p = ingest(AppData(), "Rs 300 debited from A/c XX1234 on 05-11-2026. UPI Ref 431234567811 rahulsharma@okicici").data
        p2p = Ledger.renameMerchant(p2p, "rahulsharma", "Rahul (flatmate)")
        assertEquals("Rahul (flatmate)", p2p.transactions.single().merchant)
        val later = ingest(p2p, "Rs 450 debited from A/c XX1234 on 09-11-2026. UPI Ref 431234567822 rahulsharma@okicici")
        assertEquals("Rahul (flatmate)", (later.outcome as SaveOutcome.Inserted).record.merchant)
    }

    @Test fun exportEscapesFormulasAndCommas() {
        val csv = Exporter.csv(listOf(TransactionRecord(amount = BigDecimal("10.00"), type = TransactionType.EXPENSE, merchant = "=HYPERLINK(\"x\")", notes = "a, b", date = now)))
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"x\"\")\""))
        assertTrue(csv.contains("\"a, b\""))
    }
}
