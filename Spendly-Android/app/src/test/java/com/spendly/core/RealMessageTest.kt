package com.spendly.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Messages reported from real phones. Each one failed before the fix it covers. */
class RealMessageTest {
    private val p = parser()

    private fun ignoredAs(kind: FinancialMessageKind, text: String) = assertEquals(text, ParseOutcome.Ignored(kind), p.analyze(text))

    @Test fun airtelBillReminderIsNotAnExpense() {
        ignoredAs(
            FinancialMessageKind.REMINDER,
            "Airtel Mobile bill reminder: Bill of Rs. 2238 for your Airtel Mobile 9673362999 is due on 28-NOV-26. Pay on Airtel app now: " +
                "i.airtel.in/PPpayBills . Never miss a bill - set up AutoPay and pay on time, every time https://i.airtel.in/Auto-Pay . Please ignore if already paid."
        )
        ignoredAs(FinancialMessageKind.REMINDER, "Your Jio bill of Rs 399 is due by 05-12-2026. Pay now at jio.com. Ignore if already paid.")
        ignoredAs(FinancialMessageKind.REMINDER, "Rs 1,180 will be debited from your A/c XX1234 on 01-12-2026 towards AIRTEL autopay.")
        ignoredAs(FinancialMessageKind.REMINDER, "Dear customer, your electricity bill of Rs 1,640 is due on 10-12-2026. Kindly pay before the last date to avoid late fee.")
    }

    @Test fun realPaymentsStillCountEvenWithReminderWords() {
        val paid = p.parse("Rs 2,238 debited from A/c XX1234 on 25-11-2026 towards AIRTEL bill payment. Avl Bal Rs 6,206")
        assertNotNull(paid)
        assertEquals(TransactionType.EXPENSE, paid!!.type)
        assertEquals("Airtel", paid.merchant)
    }

    @Test fun iciciAchDebitIgnoresDisputeText() {
        val r = p.parse("ICICI Bank Acc XX692 debited Rs. 5,000.00 on 23-Nov-26 InfoACH*INDIAN CL.Avl Bal Rs. 8,444.19.To dispute call 18002662 or SMS BLOCK 692 to 9215676766")!!
        assertEquals(dec("5000"), r.amount)
        assertEquals(dec("8444.19"), r.availableBalance)
        assertEquals("692", r.accountLastFour)
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals("Indian CL", r.merchant)
        assertEquals("2026-11-23", ymd(r.date))
    }

    @Test fun iciciUpiPayeeBeforeCredited() {
        val r = p.parse("ICICI Bank Acct XX692 debited for Rs 92.00 on 14-Nov-26; SHAIKH FEROZ CH credited. UPI:631807217191. Call 18002662 for dispute. SMS BLOCK 692 to 9215676766.")!!
        assertEquals("Shaikh Feroz CH", r.merchant)
        assertEquals(dec("92"), r.amount)
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals(PaymentMethod.UPI, r.paymentMethod)
        assertEquals("631807217191", r.referenceNumber)
        assertEquals("ICICI Bank", r.bankName)
    }

    @Test fun otherBankPayeeFormats() {
        val cases = mapOf(
            "Dear UPI user A/C X1234 debited by 250.0 on date 14Nov26 trf to RAMESH KUMAR Refno 431812345678. If not u? call 1800111109. -SBI" to "Ramesh Kumar",
            "Sent Rs.300.00 From HDFC Bank A/C *1234 To PRIYA SHARMA On 14/11/26 Ref 431812345679 Not You? Call 18002586161/SMS BLOCK UPI to 7308080808" to "Priya Sharma",
            "INR 450.00 debited A/c no. XX1234 14-11-26 10:12:01 UPI/P2M/431812345670/GROCERY MART Not you? SMS BLOCKUPI Cust ID to 919951860002 Axis Bank" to "Grocery Mart",
            "Rs 1,500.00 debited from your A/c XX1234 via NEFT favouring SUNRISE TUTORS on 14-11-2026. Call 1860 266 2666 if not done by you." to "Sunrise Tutors"
        )
        for ((text, merchant) in cases) {
            val r = p.parse(text)
            assertNotNull(text, r)
            assertEquals(text, merchant, r!!.merchant)
            assertTrue(text, r.type == TransactionType.EXPENSE)
        }
    }

    @Test fun boilerplateNeverBecomesTheMerchant() {
        val junk = listOf("dispute", "call", "sms block", "helpline", "avl bal")
        val texts = listOf(
            "Rs 120 debited from A/c XX1234 on 14-11-2026. To dispute call 18002662 or SMS BLOCK 1234 to 9215676766",
            "Your A/c XX1234 is debited with INR 75.00 on 14-11-2026. Not you? Call our helpline 1800 123 4567"
        )
        for (text in texts) {
            val merchant = p.parse(text)?.merchant?.lowercase() ?: continue
            assertTrue("$text -> $merchant", junk.none { merchant.contains(it) })
        }
    }
}
