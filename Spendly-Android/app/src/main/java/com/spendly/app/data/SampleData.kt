package com.spendly.app.data

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Realistic bank messages for trying the app. Only reachable from debug builds (Settings ▸ Developer). */
object SampleData {
    fun messages(now: LocalDateTime): List<Pair<String, LocalDateTime>> {
        val fmt = DateTimeFormatter.ofPattern("dd-MM-yyyy")
        val out = mutableListOf<Pair<String, LocalDateTime>>()
        for (monthsAgo in 0..2L) {
            val base = now.minusMonths(monthsAgo).withDayOfMonth(1).withHour(10)
            fun at(day: Int, hour: Int = 13): LocalDateTime {
                val date = base.withDayOfMonth(minOf(day, base.toLocalDate().lengthOfMonth())).withHour(hour)
                return if (date.isAfter(now)) now.minusHours(1) else date
            }
            fun add(day: Int, template: (String) -> String, hour: Int = 13) {
                val time = at(day, hour)
                out += template(time.format(fmt)) to time
            }
            add(1, { "Salary credited: ₹85,000 to your HDFC Bank A/c XX1234 on $it" }, 9)
            add(2, { "Your HDFC Bank A/c XX1234 has been debited by Rs. 18,000.00 on $it towards NOBROKER RENT" })
            add(3, { "ICICI Bank Acct XX9876 debited for INR 649.00 on $it at NETFLIX." })
            add(4, { "UPI txn of Rs 420 to SWIGGY successful on $it. UPI Ref 4${it.filter(Char::isDigit)}01" }, 20)
            add(6, { "Rs 1,299 spent on card XX9876 at AMAZON on $it" })
            add(8, { "UPI txn of Rs 2,140 to BIGBASKET successful on $it" })
            add(10, { "Your HDFC Bank A/c XX1234 has been debited by Rs. 1,180.00 on $it at AIRTEL." })
            add(12, { "UPI txn of Rs 365 to ZOMATO successful on $it. UPI Ref 5${it.filter(Char::isDigit)}02" }, 21)
            add(14, { "Rs 310 debited from A/c XX1234 on $it at UBER" }, 9)
            add(15, { "EMI of INR 6,500 debited from A/c XX1234 on $it BAJAJ FINSERV" })
            add(17, { "ATM withdrawal of INR 3,000 from A/c XX1234 on $it" })
            add(19, { "Transaction of INR 2,499 at MYNTRA on your ICICI Bank Credit Card XX9876 on $it" })
            add(21, { "Rs 2,500 debited from A/c XX1234 on $it at INDIAN OIL" }, 8)
            add(23, { "UPI txn of Rs 480 to SWIGGY successful on $it. UPI Ref 6${it.filter(Char::isDigit)}03" }, 20)
            add(25, { "Electricity bill payment of INR 1,640 successful from A/c XX1234 on $it" })
            add(27, { "Rs 899 debited from A/c XX1234 on $it at PVR INOX" }, 19)
        }
        return out.filter { !it.second.isAfter(now) }.sortedBy { it.second }
    }
}
