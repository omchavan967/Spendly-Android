package com.spendly.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime

internal val REFERENCE: LocalDateTime = LocalDateTime.of(2026, 11, 24, 10, 0)

internal fun parser(strict: Boolean = true, own: Set<String> = emptySet(), overrides: Map<String, SpendingCategory> = emptyMap()) =
    TransactionParser(TransactionParser.Configuration(own, overrides, strict, REFERENCE))

internal fun dec(text: String): BigDecimal = BigDecimal(text).money()

internal fun ymd(date: LocalDateTime?): String? = date?.toLocalDate()?.toString()

class TransactionParserTest {
    private fun parse(text: String, sender: String? = null): ParsedTransaction =
        assertNotNullAndGet(parser().parse(text, sender), text)

    private fun assertNotNullAndGet(value: ParsedTransaction?, text: String): ParsedTransaction {
        assertNotNull("Expected a transaction for: $text", value)
        return value!!
    }

    @Test fun hdfcDebit() {
        val r = parse("Your HDFC Bank A/c XX1234 has been debited by Rs. 1,299.00 on 21-11-2026 at AMAZON.")
        assertEquals(dec("1299"), r.amount)
        assertEquals(TransactionType.EXPENSE, r.type)
        assertEquals("Amazon", r.merchant)
        assertEquals("HDFC Bank", r.bankName)
        assertEquals("1234", r.accountLastFour)
        assertEquals("2026-11-21", ymd(r.date))
        assertEquals(SpendingCategory.SHOPPING, r.category)
        assertEquals(TransactionStatus.SUCCESSFUL, r.status)
        assertTrue(r.confidence >= 0.8)
    }

    @Test fun hdfcShortForm() {
        val r = parse("HDFC Bank: Rs. 1,299.00 debited from A/c XX1234 at AMAZON.")
        assertEquals("Amazon", r.merchant)
        assertEquals("HDFC Bank", r.bankName)
        assertEquals(TransactionType.EXPENSE, r.type)
    }

    @Test fun iciciMonthNameDate() {
        val r = parse("ICICI Bank Acct XX1234 debited for INR 850.00 on 21-Nov-26 at SWIGGY.")
        assertEquals(dec("850"), r.amount)
        assertEquals("Swiggy", r.merchant)
        assertEquals(SpendingCategory.FOOD_DINING, r.category)
        assertEquals("2026-11-21", ymd(r.date))
    }

    @Test fun creditWithBalance() {
        val r = parse("INR 25,000 credited to A/c XX1234 on 20-11-2026 by NEFT from ACME CORP. Avl Bal INR 40,000")
        assertEquals(TransactionType.INCOME, r.type)
        assertEquals(dec("25000"), r.amount)
        assertEquals(dec("40000"), r.availableBalance)
        assertEquals(PaymentMethod.BANK_TRANSFER, r.paymentMethod)
    }

    @Test fun salary() {
        val r = parse("Salary credited: ₹65,000 to your SBI A/c XX5678")
        assertEquals(SpendingCategory.SALARY, r.category)
        assertEquals(dec("65000"), r.amount)
        assertEquals("SBI", r.bankName)
    }

    @Test fun upi() {
        val r = parse("UPI txn of Rs 350 to ZOMATO successful. UPI Ref 412345678901")
        assertEquals(PaymentMethod.UPI, r.paymentMethod)
        assertEquals("Zomato", r.merchant)
        assertEquals("412345678901", r.referenceNumber)
    }

    @Test fun upiVpaMerchant() {
        val r = parse("Sent Rs.450.00 From HDFC Bank A/C *1234 To swiggy@icici On 21/11/26 Ref 432112345678")
        assertEquals("Swiggy", r.merchant)
        assertEquals(PaymentMethod.UPI, r.paymentMethod)
        assertEquals(dec("450"), r.amount)
    }

    @Test fun creditCard() {
        val r = parse("Transaction of INR 4,999 at FLIPKART on your Axis Bank Credit Card XX4321")
        assertEquals(PaymentMethod.CREDIT_CARD, r.paymentMethod)
        assertEquals("Flipkart", r.merchant)
        assertEquals("4321", r.accountLastFour)
    }

    @Test fun atm() {
        val r = parse("ATM withdrawal of INR 5,000 from A/c XX1234 on 21-11-2026")
        assertEquals(TransactionType.CASH_WITHDRAWAL, r.type)
        assertEquals(PaymentMethod.ATM, r.paymentMethod)
    }

    @Test fun refunds() {
        assertEquals(TransactionType.REFUND, parse("Refund of INR 799 has been credited to your A/c XX1234").type)
        val second = parse("₹1,299 refunded by AMAZON to your A/c XX1234 on 15-11-2026")
        assertEquals(TransactionType.REFUND, second.type)
        assertEquals("Amazon", second.merchant)
    }

    @Test fun emiBillsAndSubscriptions() {
        assertEquals(SpendingCategory.EMI_LOANS, parse("EMI of INR 4,500 debited from A/c XX1234").category)
        assertEquals(SpendingCategory.BILLS_UTILITIES, parse("Electricity bill payment of INR 2,340 successful from A/c XX1234").category)
        val netflix = parse("Your card XX1234 was charged INR 799 by NETFLIX")
        assertEquals("Netflix", netflix.merchant)
        assertEquals("Subscription", netflix.subcategory)
    }

    @Test fun creditCardBillPayment() {
        assertEquals(
            TransactionType.CREDIT_CARD_PAYMENT,
            parse("Payment of Rs 15,000 has been received towards your ICICI Bank Credit Card XX9876. Thank you").type
        )
    }

    @Test fun statuses() {
        assertEquals(TransactionStatus.FAILED, parse("Your transaction of Rs 1,200 at MYNTRA has failed. Amount if debited will be refunded.").status)
        val reversed = parse("Txn of Rs 650 at UBER on A/c XX1234 on 11-11-2026 has been reversed")
        assertEquals(TransactionStatus.REVERSED, reversed.status)
        assertEquals("Uber", reversed.merchant)
        assertEquals(TransactionStatus.PENDING, parse("Your payment of Rs 999 to AIRTEL is pending. A/c XX1234").status)
    }

    @Test fun transfers() {
        val own = parser(own = setOf("1234", "5678")).parse("Rs 20,000 transferred from A/c XX1234 to A/c XX5678 via IMPS")!!
        assertEquals(TransactionType.TRANSFER, own.type)
        assertEquals("5678", own.counterpartyAccountLastFour)
        assertEquals(TransactionType.TRANSFER, parse("Rs 5,000 debited from A/c XX1234 for self transfer").type)
    }

    @Test fun rememberedCategory() {
        val r = parser(overrides = mapOf("amazon" to SpendingCategory.HOUSEHOLD)).parse("Rs 499 debited from A/c XX1234 at AMZN Mktp")!!
        assertEquals("Amazon", r.merchant)
        assertEquals(SpendingCategory.HOUSEHOLD, r.category)
    }

    @Test fun ignoredMessages() {
        val p = parser()
        assertEquals(ParseOutcome.Ignored(FinancialMessageKind.OTP), p.analyze("123456 is your OTP for txn of Rs 2,000 at AMAZON. Do not share it with anyone."))
        assertEquals(ParseOutcome.Ignored(FinancialMessageKind.PROMOTIONAL), p.analyze("Congratulations! You are eligible for a pre-approved personal loan of Rs 5,00,000. Apply now!"))
        assertEquals(ParseOutcome.Ignored(FinancialMessageKind.REMINDER), p.analyze("Reminder: EMI of Rs 4,500 is due on 05-12-2026. Please maintain balance."))
        assertEquals(ParseOutcome.Ignored(FinancialMessageKind.REMINDER), p.analyze("Your credit card statement is generated. Total amt due Rs 12,450. Min amt due Rs 620. Pay by 10-12-2026"))
        assertEquals(ParseOutcome.Ignored(FinancialMessageKind.COLLECT_REQUEST), p.analyze("RAHUL has requested money of Rs 500 on Google Pay. Approve the request in the app"))
        assertEquals(ParseOutcome.Ignored(FinancialMessageKind.BALANCE_NOTIFICATION), p.analyze("Available balance in your A/c XX1234 as on 21-11-2026 is Rs 45,000.00"))
    }

    @Test fun lenientMode() {
        assertNull(parser().parse("AMAZON ₹1,299"))
        val r = parser(strict = false).parse("AMAZON ₹1,299")!!
        assertEquals("Amazon", r.merchant)
        assertEquals(TransactionType.EXPENSE, r.type)
    }

    @Test fun paymentAppAndSender() {
        val app = parse("You paid ₹120 to Chai Point via PhonePe")
        assertEquals(PaymentMethod.UPI, app.paymentMethod)
        assertEquals("PhonePe", app.bankName)
        assertEquals("Chai Point", app.merchant)
        val kotak = parse("Rs 300 spent on card XX1111 at UBER", "VM-KOTAKB")
        assertEquals("Kotak Mahindra Bank", kotak.bankName)
        assertEquals(SpendingCategory.TRAVEL, kotak.category)
    }

    @Test fun allBanksDetected() {
        val registry = BankRegistry()
        val cases = mapOf(
            "HDFC Bank" to "HDFC Bank", "ICICI Bank" to "ICICI Bank", "SBI" to "SBI", "Axis Bank" to "Axis Bank",
            "Kotak Bank" to "Kotak Mahindra Bank", "IndusInd Bank" to "IndusInd Bank", "Yes Bank" to "Yes Bank",
            "IDFC FIRST Bank" to "IDFC FIRST Bank", "Bank of Baroda" to "Bank of Baroda", "PNB" to "Punjab National Bank",
            "Canara Bank" to "Canara Bank", "Union Bank of India" to "Union Bank of India", "Federal Bank" to "Federal Bank",
            "RBL Bank" to "RBL Bank", "AU Small Finance Bank" to "AU Small Finance Bank", "GPay" to "Google Pay",
            "PhonePe" to "PhonePe", "Paytm" to "Paytm", "Amazon Pay" to "Amazon Pay", "BHIM" to "BHIM"
        )
        for ((alias, expected) in cases) {
            assertEquals(alias, expected, registry.detect("Rs 100 debited via $alias")?.name)
        }
    }
}

class AmountAndDateTest {
    @Test fun amountFormats() {
        assertEquals(dec("1299"), AmountExtractor.transactionAmount("₹1,299 paid"))
        assertEquals(dec("100000"), AmountExtractor.transactionAmount("Rs 1,00,000 debited"))
        assertEquals(dec("1299"), AmountExtractor.transactionAmount("INR1299 spent"))
        assertEquals(dec("1299.50"), AmountExtractor.transactionAmount("1.299,50 INR spent"))
        assertEquals(dec("12.5"), AmountExtractor.transactionAmount("Rs.12.50 debited"))
        assertEquals(dec("500"), AmountExtractor.transactionAmount("Avl Bal Rs 9,000. Rs 500 debited"))
    }

    @Test fun dateFormats() {
        val d = DateExtractor(REFERENCE)
        assertEquals("2026-11-21", ymd(d.extractDate("on 21/11/26")))
        assertEquals("2026-11-21", ymd(d.extractDate("on 21.11.2026")))
        assertEquals("2026-11-21", ymd(d.extractDate("on 21Nov26")))
        assertEquals("2026-11-21", ymd(d.extractDate("on 2026-11-21")))
        assertEquals("2026-11-21", ymd(d.extractDate("Nov 21, 2026")))
        assertEquals("2025-12-30", ymd(d.extractDate("on 30 Dec")))
        val timed = d.extractDate("on 21-11-2026 at 08:45 pm")!!
        assertEquals(20, timed.hour)
        assertEquals(45, timed.minute)
    }
}

class DetectionTest {
    private val now = REFERENCE

    @Test fun duplicates() {
        val detector = DuplicateDetector()
        val a = TransactionFingerprint("a", dec("450"), now, "Swiggy", TransactionType.EXPENSE, "1234")
        val sameRef = TransactionFingerprint("b", dec("1"), now.minusDays(30), null, TransactionType.EXPENSE, referenceNumber = "R12345678")
        val sameRef2 = sameRef.copy(id = "c", amount = dec("2"))
        assertTrue(detector.verdict(a.copy(id = "x", merchant = "SWIGGY"), listOf(a)) is DuplicateVerdict.Duplicate)
        assertEquals(1.0, detector.score(sameRef, sameRef2), 0.0)
        assertEquals(DuplicateVerdict.Unique, detector.verdict(a.copy(id = "y", amount = dec("451")), listOf(a)))
        assertEquals(DuplicateVerdict.Unique, detector.verdict(a.copy(id = "z", date = now.plusDays(6)), listOf(a)))
    }

    @Test fun recurring() {
        val items = (0 until 4).map { RecurringInput("n$it", "Netflix", dec("649"), now.minusMonths(it.toLong()), SpendingCategory.ENTERTAINMENT) } +
            listOf(RecurringInput("s1", "Swiggy", dec("320"), now, SpendingCategory.FOOD_DINING), RecurringInput("s2", "Swiggy", dec("280"), now.minusDays(2), SpendingCategory.FOOD_DINING))
        val patterns = RecurringDetector().detect(items)
        assertEquals(1, patterns.size)
        assertEquals(RecurrenceFrequency.MONTHLY, patterns[0].frequency)
        assertEquals(dec("649"), patterns[0].monthlyEquivalent)
    }

    @Test fun transferPairs() {
        val legs = listOf(
            TransferMatcher.Leg("out", dec("20000"), now, TransactionType.EXPENSE, "1234"),
            TransferMatcher.Leg("in", dec("20000"), now.plusHours(1), TransactionType.INCOME, "5678"),
            TransferMatcher.Leg("other", dec("20000"), now, TransactionType.INCOME, "9999")
        )
        assertEquals(listOf(TransferMatcher.Pair("out", "in")), TransferMatcher().findPairs(legs, setOf("1234", "5678")))
    }

    @Test fun csvImport() {
        val csv = "Date,Narration,Withdrawal Amt.,Deposit Amt.,Closing Balance\n" +
            "21/11/26,UPI/412345678901/SWIGGY/swiggy@icici,450.00,,9550.00\n" +
            "22/11/26,\"SALARY NOV, ACME\",,65000.00,74550.00\n" +
            "23/11/26,Refund AMAZON,,1299.00,75849.00\n"
        val rows = CsvImporter.parseRows(csv)
        val mapping = CsvImporter.detectMapping(rows)
        assertTrue(mapping.isComplete)
        val txns = CsvImporter(parser()).transactions(rows, mapping)
        assertEquals(3, txns.size)
        assertEquals("Swiggy", txns[0].merchant)
        assertEquals(TransactionType.EXPENSE, txns[0].type)
        assertEquals(TransactionType.INCOME, txns[1].type)
        assertEquals(SpendingCategory.SALARY, txns[1].category)
        assertEquals(TransactionType.REFUND, txns[2].type)
    }

    @Test fun csvSignedAmounts() {
        val rows = CsvImporter.parseRows("Date;Description;Amount\n2026-11-20;NETFLIX.COM;-649\n2026-11-21;Interest credit;12.40")
        val txns = CsvImporter(parser()).transactions(rows, CsvImporter.detectMapping(rows))
        assertEquals(TransactionType.EXPENSE, txns[0].type)
        assertEquals("Netflix", txns[0].merchant)
        assertEquals(TransactionType.INCOME, txns[1].type)
    }
}
