package com.memoryvault.app.quality

import java.util.Locale

/**
 * Generators for the long-document set. All data is invented. A generator returns the document's lines and its facts: the
 * exact strings that questions are anchored on (see [LongDocs]). A look-alike is made by the same generator with other
 * numbers, so a question about one month's figure has exactly one right item.
 */
internal class Built(val lines: List<String>, val facts: Map<String, String>)

/** A repeatable source of numbers (java.util.Random is specified exactly, so every run builds the same documents). */
internal class Rng(seed: Long) {
    private val random = java.util.Random(seed)
    fun int(from: Int, until: Int): Int = from + random.nextInt(until - from)
    fun <T> pick(list: List<T>): T = list[random.nextInt(list.size)]
    fun digits(n: Int): String = buildString { repeat(n) { append(random.nextInt(10)) } }
    fun digitsNoZero(n: Int): String = buildString { repeat(n) { append(1 + random.nextInt(9)) } }
}

internal object Money {
    /** Paise as rupees with Indian grouping: 13642055 is "1,36,420.55". */
    fun inr(paise: Long): String {
        val negative = paise < 0
        val p = kotlin.math.abs(paise)
        return (if (negative) "-" else "") + whole(p / 100) + "." + String.format(Locale.US, "%02d", p % 100)
    }

    /** Rupees with Indian grouping: 1000000 is "10,00,000". */
    fun whole(rupees: Long): String {
        val s = rupees.toString()
        if (s.length <= 3) return s
        val head = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        return head + "," + s.takeLast(3)
    }
}

internal fun wrap(text: String, width: Int): List<String> {
    val lines = ArrayList<String>()
    val current = StringBuilder()
    for (word in text.split(' ')) {
        if (current.isNotEmpty() && current.length + 1 + word.length > width) {
            lines.add(current.toString())
            current.clear()
        }
        if (current.isNotEmpty()) current.append(' ')
        current.append(word)
    }
    if (current.isNotEmpty()) lines.add(current.toString())
    return lines
}

internal fun <T> pagesOf(lines: List<T>, perPage: Int): List<List<T>> = lines.chunked(perPage)

// ---------------------------------------------------------------------------------------------------------------------
// Bank statements
// ---------------------------------------------------------------------------------------------------------------------

internal class Special(val key: String, val narration: String, val ref: String, val debit: Long = 0, val credit: Long = 0) {
    /** The row's text from the narration to the amount: unique, and it holds the answer. */
    fun anchor(): String = "$narration | $ref | " + if (debit > 0) Money.inr(debit) else "- | " + Money.inr(credit)
}

internal class BankSpec(
    val bank: String, val branch: String, val ifsc: String, val micr: String, val holder: String, val account: String,
    val month: String, val mon: String, val year: Int, val days: Int, val seed: Long, val opening: Long,
    val stmtNo: String, val rows: Int, val specials: Map<Int, Special>,
)

internal object BankStatements {

    private val narrations = listOf(
        "UPI/SWIGGY/%s/Food", "UPI/AMAZON PAY/%s/Shopping", "POS/BIGBASKET/%s", "ATM WDL/INDIRANAGAR/%s", "UPI/UBER INDIA/%s/Ride",
        "UPI/ZERODHA BROKING/%s", "POS/RELIANCE FRESH/%s", "UPI/BOOKMYSHOW/%s", "UPI/PHONEPE/%s/Recharge", "POS/DECATHLON/%s",
        "UPI/IRCTC/%s/Ticket", "UPI/NETFLIX/%s", "POS/APOLLO PHARMACY/%s", "UPI/BLINKIT/%s", "UPI/MYNTRA/%s/Shopping",
        "IMPS/%s/FRIEND TRANSFER", "UPI/CAFE COFFEE DAY/%s", "POS/MEGAMART/%s", "UPI/DUNZO/%s", "POS/LANDMARK BOOKS/%s",
    )

    private val shortNarrations = listOf(
        "UPI/ZOMATO/%s", "UPI/AMAZON/%s", "POS/D-MART/%s", "ATM WDL/KOTHRUD", "UPI/OLA CABS/%s", "POS/CROMA/%s", "UPI/BIGBASKET/%s",
        "UPI/PHONEPE/%s", "POS/MEDPLUS/%s", "UPI/IRCTC/%s", "UPI/SWIGGY/%s", "POS/FOOD BAZAAR/%s",
    )

    private fun fill(template: String, rng: Rng, digits: Int) = template.replace("%s", rng.digits(digits))

    fun build(s: BankSpec): Built {
        val rng = Rng(s.seed)
        val lines = ArrayList<String>()
        lines += listOf(
            s.bank.uppercase(Locale.US), "Statement of Account - Savings Account",
            "Branch: ${s.branch}   IFSC: ${s.ifsc}   MICR: ${s.micr}",
            "Account holder: ${s.holder}", "Account number: ${s.account}",
            "Statement period: 01 ${s.mon} ${s.year} to ${s.days} ${s.mon} ${s.year}", "Statement no: ${s.stmtNo}",
            "Opening balance as on 01 ${s.mon} ${s.year}: Rs ${Money.inr(s.opening)}",
            "Date | Narration | Chq/Ref no | Withdrawal | Deposit | Balance",
        )
        val facts = LinkedHashMap<String, String>()
        var balance = s.opening
        var totalDebit = 0L
        var totalCredit = 0L
        var debitCount = 0
        var creditCount = 0
        for (i in 0 until s.rows) {
            val day = 1 + i * (s.days - 1) / (s.rows - 1)
            val sp = s.specials[i]
            var narration: String
            var ref: String
            var debit = 0L
            var credit = 0L
            if (sp != null) {
                narration = sp.narration
                ref = sp.ref
                debit = sp.debit
                credit = sp.credit
                facts["${sp.key}.anchor"] = sp.anchor()
                facts["${sp.key}.ref"] = sp.ref
                facts["${sp.key}.amount"] = Money.inr(if (debit > 0) debit else credit)
            } else {
                narration = fill(rng.pick(narrations), rng, 10)
                ref = rng.digits(12)
                if (i % 9 == 5) credit = rng.int(120000, 2400000).toLong() else debit = rng.int(8500, 420000).toLong()
                if (debit > balance) {
                    credit = debit
                    debit = 0
                }
            }
            balance += credit - debit
            totalDebit += debit
            totalCredit += credit
            if (debit > 0) debitCount++ else creditCount++
            lines += String.format(
                Locale.US, "%02d %s | %s | %s | %s | %s | %s", day, s.mon, narration, ref,
                if (debit > 0) Money.inr(debit) else "-", if (credit > 0) Money.inr(credit) else "-", Money.inr(balance),
            )
        }
        val closing = "Closing balance as on ${s.days} ${s.mon} ${s.year}: Rs ${Money.inr(balance)}"
        val totals = "Total withdrawals: Rs ${Money.inr(totalDebit)}   Total deposits: Rs ${Money.inr(totalCredit)}"
        val genRef = "NB/GEN/${rng.digits(10)}"
        lines += listOf(
            closing, totals,
            "Number of debit entries: $debitCount   Number of credit entries: $creditCount",
            "Unless the constituent notifies the bank of any discrepancy within 15 days of this statement, it is deemed correct.",
            "This is a computer generated statement and does not require a signature.",
            "Registered office: ${s.bank}, 14 Cunningham Road, Bengaluru 560052   CIN: U65191KA1998PLC023774",
            "Customer care: 1800 425 7720   Email: care@northfieldbank.example",
            "Statement generated on ${s.days} ${s.mon} ${s.year}   Ref: $genRef",
        )
        facts["opening"] = Money.inr(s.opening)
        facts["opening.anchor"] = "Opening balance as on 01 ${s.mon} ${s.year}: Rs ${Money.inr(s.opening)}"
        facts["stmtNo"] = s.stmtNo
        facts["stmtNo.anchor"] = "Statement no: ${s.stmtNo}"
        facts["closing"] = Money.inr(balance)
        facts["closing.anchor"] = closing
        facts["totalDebit"] = Money.inr(totalDebit)
        facts["totalDebit.anchor"] = "Total withdrawals: Rs ${Money.inr(totalDebit)}"
        facts["genRef"] = genRef
        facts["genRef.anchor"] = "Ref: $genRef"
        facts["debitCount"] = debitCount.toString()
        return Built(lines, facts)
    }

    /** The scanned statement: narrow fixed-width rows (the picture of a page is about 60 characters wide). */
    fun buildScan(s: BankSpec): Built {
        val rng = Rng(s.seed)
        val lines = ArrayList<String>()
        lines += listOf(
            s.bank.uppercase(Locale.US), "ACCOUNT STATEMENT - SAVINGS",
            "Branch: ${s.branch}", "IFSC: ${s.ifsc}",
            "Holder: ${s.holder}", "A/c no: ${s.account}",
            "Period: 01 ${s.mon} ${s.year} to ${s.days} ${s.mon} ${s.year}", "Statement no: ${s.stmtNo}",
            "Opening balance: Rs ${Money.inr(s.opening)}",
            "Date   Particulars                  Amount     Balance",
        )
        val facts = LinkedHashMap<String, String>()
        var balance = s.opening
        var totalDebit = 0L
        var debitCount = 0
        for (i in 0 until s.rows) {
            val day = 1 + i * (s.days - 1) / (s.rows - 1)
            val sp = s.specials[i]
            val narration: String
            var debit = 0L
            var credit = 0L
            if (sp != null) {
                narration = sp.narration
                debit = sp.debit
                credit = sp.credit
            } else {
                narration = fill(rng.pick(shortNarrations), rng, 4)
                if (i % 9 == 5) credit = rng.int(120000, 2400000).toLong() else debit = rng.int(8500, 420000).toLong()
                if (debit > balance) {
                    credit = debit
                    debit = 0
                }
            }
            balance += credit - debit
            totalDebit += debit
            if (debit > 0) debitCount++
            val amount = Money.inr(if (debit > 0) debit else credit)
            val line = String.format(Locale.US, "%02d %s %-26s %10s %s %11s", day, s.mon, narration, amount, if (debit > 0) "Dr" else "Cr", Money.inr(balance))
            lines += line
            if (sp != null) {
                facts["${sp.key}.anchor"] = narration
                facts["${sp.key}.amount"] = amount
            }
        }
        val closing = "Closing balance: Rs ${Money.inr(balance)}"
        lines += listOf(
            closing, "Total withdrawals: Rs ${Money.inr(totalDebit)}",
            "Debit entries: $debitCount",
            "Please report any error within 15 days of this statement.",
            "Computer generated statement, no signature required.",
            "Riverbend Cooperative Bank, 7 Tilak Road, Pune 411002",
            "Helpline 1800 233 4410  Ref: RB/${rng.digits(9)}",
        )
        facts["opening"] = Money.inr(s.opening)
        facts["stmtNo"] = s.stmtNo
        facts["stmtNo.anchor"] = "Statement no: ${s.stmtNo}"
        facts["closing"] = Money.inr(balance)
        facts["closing.anchor"] = closing
        facts["totalDebit"] = Money.inr(totalDebit)
        facts["totalDebit.anchor"] = "Total withdrawals: Rs ${Money.inr(totalDebit)}"
        facts["debitCount"] = debitCount.toString()
        return Built(lines, facts)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Electricity and mobile bills
// ---------------------------------------------------------------------------------------------------------------------

internal class ElectricitySpec(
    val month: String, val mon: String, val year: Int, val billNo: String, val billDate: String, val dueDate: String,
    val periodFrom: String, val periodTo: String, val days: Int, val prevRead: Int, val units: Int, val seed: Long,
    val receiptNo: String, val lastPaidOn: String,
)

internal object ElectricityBills {
    // Slabs: units up to, rate in paise per unit.
    private val slabs = listOf(100 to 415L, 200 to 560L, 300 to 715L, Int.MAX_VALUE to 840L)

    fun build(s: ElectricitySpec): Built {
        val rng = Rng(s.seed)
        val facts = LinkedHashMap<String, String>()
        val slabRows = ArrayList<String>()
        var energy = 0L
        var from = 0
        for ((upTo, rate) in slabs) {
            val inSlab = (minOf(s.units, upTo) - from).coerceAtLeast(0)
            val amount = inSlab * rate
            energy += amount
            val label = if (upTo == Int.MAX_VALUE) "${from + 1} and above" else "${from + 1} - $upTo"
            slabRows += String.format(Locale.US, "%-16s %6d %10s %14s", label, inSlab, Money.inr(rate), Money.inr(amount))
            from = upTo
            if (upTo == Int.MAX_VALUE) break
        }
        val fixed = 5 * 13500L
        val fac = s.units * 46L
        val duty = (energy + fixed + fac) * 9 / 100
        val meterRent = 4000L
        val arrears = 0L
        val payable = energy + fixed + fac + duty + meterRent + arrears
        val readTo = s.prevRead + s.units
        val lines = ArrayList<String>()
        lines += listOf(
            "SUNRISE POWER COMPANY LIMITED",
            "Tax Invoice cum Bill of Supply - Low Tension Domestic (LT-1)",
            "Bill no: ${s.billNo}      Bill date: ${s.billDate}",
            "Consumer name: Meera Iyer",
            "Consumer no: 4821 7733 09      Meter no: SP-3382919      Sanctioned load: 5 kW",
            "Service address: Flat 402, Lakeview Residency, 3rd Cross, Indiranagar, Bengaluru 560038",
            "Billing period: ${s.periodFrom} to ${s.periodTo} (${s.days} days)",
            "AMOUNT PAYABLE BY DUE DATE: Rs ${Money.inr(payable)}      DUE DATE: ${s.dueDate}",
            "",
            "METER READING",
            "Previous reading (${s.periodFrom}): ${s.prevRead} kWh",
            "Present reading (${s.periodTo}): $readTo kWh",
            "Multiplication factor: 1      Units consumed: ${s.units} kWh      Reading status: Actual",
            "",
            "ENERGY CHARGES",
            "Slab (units)      Units   Rate Rs/unit   Amount (Rs)",
        )
        lines += slabRows
        lines += listOf(
            String.format(Locale.US, "%-16s %6d %10s %14s", "Total energy", s.units, "", Money.inr(energy)),
            "",
            "OTHER CHARGES AND TAXES",
            "Fixed charge (5 kW at Rs 135.00 per kW): Rs ${Money.inr(fixed)}",
            "Fuel adjustment surcharge (${s.units} units at 46 paise): Rs ${Money.inr(fac)}",
            "Electricity duty (9% of energy, fixed and fuel charges): Rs ${Money.inr(duty)}",
            "Meter rent: Rs ${Money.inr(meterRent)}",
            "Arrears brought forward: Rs ${Money.inr(arrears)}",
            "Total amount payable: Rs ${Money.inr(payable)}",
            "",
            "METER READING HISTORY",
            "Month | Previous kWh | Present kWh | Units | Meter status",
        )
        var back = s.prevRead
        val history = ArrayList<String>()
        for (m in listOf("Jun", "May", "Apr", "Mar", "Feb", "Jan")) {
            val u = rng.int(180, 420)
            history += "$m ${s.year} | ${back - u} | $back | $u | Normal"
            back -= u
        }
        lines += history.reversed()
        lines += listOf(
            "",
            "PAYMENT HISTORY",
            "Month | Units | Billed Rs | Paid on | Receipt no",
        )
        val months = listOf("Oct", "Nov", "Dec", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug")
        val shown = months.takeLast(11)
        for ((index, m) in shown.withIndex()) {
            val receipt = if (index == shown.size - 1) s.receiptNo else "SPR" + rng.digits(10)
            val paidOn = if (index == shown.size - 1) s.lastPaidOn else "${rng.int(5, 20)} ${shown[index + 1]} ${s.year}"
            val yearOf = if (m in listOf("Oct", "Nov", "Dec")) s.year - 1 else s.year
            lines += "$m $yearOf | ${rng.int(180, 420)} | ${Money.inr(rng.int(180000, 420000).toLong())} | $paidOn | $receipt"
        }
        lines += listOf(
            "",
            "IMPORTANT",
            "Payment after the due date attracts a late payment surcharge of 1.25% per month on the amount outstanding.",
            "If the bill is not paid within 30 days of the due date a disconnection notice will be issued under section 56 of the Electricity Act.",
            "Pay online at pay.sunrisepower.example, by UPI to the BBPS biller id SUNRISEPOWER, or at any authorised collection centre.",
            "Meter complaints: write to the Assistant Executive Engineer, Indiranagar sub-division, quoting the consumer number.",
            "Helpline 1912 (24 hours)   Billing queries 080 4123 9087 (9 am to 6 pm, Monday to Saturday)",
            "Please keep the receipt number of your last payment for reference. Received payments up to ${s.billDate} are reflected in this bill.",
        )
        facts["billNo"] = s.billNo
        facts["billNo.anchor"] = "Bill no: ${s.billNo}"
        facts["payable"] = Money.inr(payable)
        facts["payable.anchor"] = "AMOUNT PAYABLE BY DUE DATE: Rs ${Money.inr(payable)}"
        facts["units"] = s.units.toString()
        facts["units.anchor"] = "Units consumed: ${s.units} kWh"
        facts["fac"] = Money.inr(fac)
        facts["fac.anchor"] = "Fuel adjustment surcharge (${s.units} units at 46 paise): Rs ${Money.inr(fac)}"
        facts["duty"] = Money.inr(duty)
        facts["duty.anchor"] = "Electricity duty (9% of energy, fixed and fuel charges): Rs ${Money.inr(duty)}"
        facts["receipt"] = s.receiptNo
        facts["receipt.anchor"] = "| ${s.lastPaidOn} | ${s.receiptNo}"
        facts["fixed"] = Money.inr(fixed)
        return Built(lines, facts)
    }
}

internal class MobileSpec(
    val month: String, val mon: String, val year: Int, val billNo: String, val billDate: String, val dueDate: String,
    val seed: Long, val dataGb: String, val roaming: Long, val longCall: String, val longCallTo: String,
    val isdNumber: String, val isdCharge: String,
)

internal object MobileBills {
    fun build(s: MobileSpec): Built {
        val rng = Rng(s.seed)
        val facts = LinkedHashMap<String, String>()
        val rental = 59900L
        val addOn = 19900L
        val isd = 13400L
        val sms = 2500L
        val vas = 4900L
        val taxable = rental + addOn + s.roaming + isd + sms + vas
        val gst = taxable * 18 / 100
        val total = taxable + gst
        val lines = ArrayList<String>()
        lines += listOf(
            "ZENITH MOBILE PRIVATE LIMITED",
            "Postpaid Bill - Tax Invoice",
            "Bill no: ${s.billNo}      Bill date: ${s.billDate}      Due date: ${s.dueDate}",
            "Account holder: Meera Iyer      Mobile number: 98450 31276",
            "Plan: Zenith Max 599 (plan code ZX-599-PP24)      Billing cycle: 1st to last day of the month",
            "TOTAL AMOUNT DUE: Rs ${Money.inr(total)}",
            "",
            "USAGE SUMMARY ${s.month.uppercase(Locale.US)} ${s.year}",
            "Data used: ${s.dataGb} GB of 3 GB per day fair-use      Local calls: ${rng.int(310, 640)} minutes      SMS: ${rng.int(12, 90)}",
            "Free ISD minutes used: ${rng.int(2, 38)}      Roaming days: ${if (s.roaming > 0) 6 else 0}",
            "",
            "CHARGES",
            "Description | Amount Rs",
            "Monthly plan rental | ${Money.inr(rental)}",
            "Data add-on pack 20 GB | ${Money.inr(addOn)}",
            "International roaming - UAE pack | ${Money.inr(s.roaming)}",
            "ISD calls | ${Money.inr(isd)}",
            "SMS charges | ${Money.inr(sms)}",
            "Value added services | ${Money.inr(vas)}",
            "Taxable value | ${Money.inr(taxable)}",
            "GST at 18% | ${Money.inr(gst)}",
            "Total | ${Money.inr(total)}",
            "",
            "ITEMISED OUTGOING CALLS",
            "Date | Time | Number dialled | Duration | Charge Rs",
        )
        val callCount = 52
        val specialIndex = 44
        for (i in 0 until callCount) {
            val day = 1 + i * 27 / (callCount - 1)
            val time = String.format(Locale.US, "%02d:%02d", rng.int(7, 23), rng.int(0, 60))
            if (i == 33) {
                lines += "${String.format(Locale.US, "%02d", day)} ${s.mon} | $time | ${s.isdNumber} | 00:21:07 | ${s.isdCharge}"
            } else if (i == specialIndex) {
                lines += "${String.format(Locale.US, "%02d", day)} ${s.mon} | $time | ${s.longCallTo} | ${s.longCall} | 0.00"
            } else {
                val number = if (i % 5 == 4) "080 ${rng.digitsNoZero(4)} ${rng.digitsNoZero(4)}" else "9${rng.digits(4)} ${rng.digits(5)}"
                val duration = String.format(Locale.US, "00:%02d:%02d", rng.int(0, 9), rng.int(0, 60))
                lines += "${String.format(Locale.US, "%02d", day)} ${s.mon} | $time | $number | $duration | ${Money.inr(rng.int(0, 900).toLong())}"
            }
        }
        lines += listOf(
            "",
            "Pay before the due date to avoid a late fee of Rs 100.00 and a reduced credit limit.",
            "Pay in the Zenith app, by UPI or at any Zenith store. For disputes write to nodal.officer@zenithmobile.example within 60 days.",
            "Customer care 198 from your Zenith number, or 1800 102 4455 from any phone.",
        )
        facts["billNo"] = s.billNo
        facts["billNo.anchor"] = "Bill no: ${s.billNo}"
        facts["total"] = Money.inr(total)
        facts["total.anchor"] = "TOTAL AMOUNT DUE: Rs ${Money.inr(total)}"
        facts["data"] = s.dataGb
        facts["data.anchor"] = "Data used: ${s.dataGb} GB"
        facts["roaming"] = Money.inr(s.roaming)
        facts["roaming.anchor"] = "International roaming - UAE pack | ${Money.inr(s.roaming)}"
        facts["gst"] = Money.inr(gst)
        facts["gst.anchor"] = "GST at 18% | ${Money.inr(gst)}"
        facts["isd"] = s.isdCharge
        facts["isd.anchor"] = "${s.isdNumber} | 00:21:07 | ${s.isdCharge}"
        facts["longCall"] = s.longCall
        facts["longCall.anchor"] = "${s.longCallTo} | ${s.longCall}"
        return Built(lines, facts)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Discharge summary, screenshot, notices
// ---------------------------------------------------------------------------------------------------------------------

internal object DischargeSummary {
    fun build(): Built {
        val facts = LinkedHashMap<String, String>()
        val bill = listOf(
            "Room and nursing charges (5 days)" to 4250000L, "Cardiac care unit (2 days)" to 7800000L, "Cath lab and procedure charges" to 6500000L,
            "Drug-eluting stent 3.0 x 28 mm" to 11900000L, "Medicines and consumables" to 3184000L, "Investigations" to 2216000L,
            "Professional fees" to 3000000L,
        )
        val total = bill.sumOf { it.second }
        val lines = ArrayList<String>()
        lines += listOf(
            "CITYCARE MULTISPECIALITY HOSPITAL, PUNE",
            "DISCHARGE SUMMARY",
            "UHID: CMH-2026-0057731      IP no: IP/26/08817",
            "Patient: Suresh Kulkarni      Age / sex: 58 years / male",
            "Admitted: 02 Oct 2026 18:40      Discharged: 07 Oct 2026 11:15      Length of stay: 5 days",
            "Consultant: Dr. Anita Rao, Interventional Cardiology      Ward: Cardiac care unit, then cardiac ward 3B",
            "",
            "DIAGNOSIS",
            "Acute inferior wall ST-elevation myocardial infarction (Killip class I). Type 2 diabetes mellitus. Systemic hypertension.",
            "",
            "PROCEDURE",
            "Primary percutaneous coronary intervention on 02 Oct 2026: one drug-eluting stent 3.0 x 28 mm to the right coronary artery.",
            "Left anterior descending artery 40% stenosis and left circumflex artery 30% stenosis, managed medically.",
            "",
            "PRESENTING COMPLAINTS",
        )
        lines += wrap(
            "Central chest pain with sweating for three hours before arrival, radiating to the left arm, with two episodes of vomiting. " +
                "No history of syncope. Known diabetic for 9 years and hypertensive for 6 years, both on regular treatment. Non-smoker. " +
                "No previous cardiac event. Family history of coronary artery disease in the father at the age of 61.",
            110,
        )
        lines += listOf("", "HOSPITAL COURSE")
        lines += wrap(
            "The patient was brought to the emergency department with an electrocardiogram showing ST elevation in leads II, III and aVF. " +
                "He was loaded with aspirin 300 mg and ticagrelor 180 mg and taken for primary angioplasty within 52 minutes of arrival. " +
                "The right coronary artery was totally occluded in its mid segment and was opened with a single drug-eluting stent with TIMI 3 flow at the end. " +
                "The post-procedure period in the cardiac care unit was uneventful. There was no arrhythmia, no heart failure and no access-site bleeding. " +
                "Chest pain was relieved within an hour of the procedure. Blood sugars were managed with insulin for the first two days and then " +
                "with metformin. The patient was mobilised on day two, shifted to the ward on day three and discharged in stable condition on day five.",
            110,
        )
        lines += listOf(
            "",
            "INVESTIGATIONS",
            "Test | Result | Reference",
            "Haemoglobin | 13.1 g/dL | 13.0 - 17.0",
            "Total leukocyte count | 11,400 per cu mm | 4,000 - 11,000",
            "Platelet count | 2.31 lakh per cu mm | 1.5 - 4.1 lakh",
            "Serum creatinine | 1.1 mg/dL | 0.7 - 1.3",
            "Troponin I (peak) | 18.7 ng/mL | below 0.04",
            "Fasting blood glucose | 164 mg/dL | 70 - 100",
            "Total cholesterol | 212 mg/dL | below 200",
            "LDL cholesterol | 141 mg/dL | below 100",
            "Echocardiogram | Ejection fraction 45%, inferior wall hypokinesia | -",
            "",
            "MEDICATIONS ON DISCHARGE",
            "Medicine | Dose | When | Duration",
            "Tab Aspirin | 75 mg | once daily after lunch | lifelong",
            "Tab Ticagrelor | 90 mg | twice daily | 12 months",
            "Tab Atorvastatin | 40 mg | once daily at night | lifelong",
            "Tab Metoprolol succinate | 25 mg | once daily in the morning | 6 months, then review",
            "Tab Ramipril | 2.5 mg | once daily at night | lifelong",
            "Tab Metformin | 500 mg | twice daily after meals | continue",
            "Tab Pantoprazole | 40 mg | once daily before breakfast | 3 months",
            "",
            "ADVICE",
        )
        lines += wrap(
            "Low-salt, low-fat diabetic diet. Walk 10 minutes twice a day and increase gradually. No driving for 2 weeks. No heavy lifting for 4 weeks. " +
                "Do not stop aspirin or ticagrelor without asking the cardiologist. Return to the emergency department at once for chest pain, " +
                "breathlessness, fainting or bleeding from the wrist. Enrol in the cardiac rehabilitation programme after the first visit.",
            110,
        )
        lines += listOf(
            "",
            "FOLLOW-UP",
            "Cardiology OPD on 21 Oct 2026 at 10:30 AM, Room 14, with Dr. Anita Rao. Fasting lipid profile and HbA1c are due after 6 weeks.",
            "Echocardiogram after 3 months. Emergency number 020 5528 7710 (24 hours).",
            "",
            "BILLING SUMMARY",
            "Item | Amount Rs",
        )
        for ((item, paise) in bill) lines += "$item | ${Money.inr(paise)}"
        lines += listOf(
            "Total hospital bill | ${Money.inr(total)}",
            "Insurance pre-authorisation received: Rs 3,00,000.00   Balance paid by patient: ${Money.inr(total - 30000000L)}",
            "",
            "Prepared by: Dr. Vikram Joshi, Resident      Verified by: Dr. Anita Rao      Printed on 07 Oct 2026 11:48",
        )
        facts["uhid"] = "CMH-2026-0057731"
        facts["uhid.anchor"] = "UHID: CMH-2026-0057731"
        facts["artery.anchor"] = "to the right coronary artery."
        facts["meto.anchor"] = "Tab Metoprolol succinate | 25 mg"
        facts["followup.anchor"] = "Cardiology OPD on 21 Oct 2026 at 10:30 AM"
        facts["total"] = Money.inr(total)
        facts["total.anchor"] = "Total hospital bill | ${Money.inr(total)}"
        facts["glucose.anchor"] = "Fasting blood glucose | 164 mg/dL"
        facts["drive.anchor"] = "No driving for 2 weeks"
        facts["lift.anchor"] = "No heavy lifting for 4 weeks"
        return Built(lines, facts)
    }
}

internal object ForwardedScreenshot {
    /** A forwarded booking confirmation, wrapped to the width of a phone screenshot (about 36 characters). */
    fun build(): Built {
        val facts = LinkedHashMap<String, String>()
        val raw = listOf(
            "Forwarded",
            "Rohan Deshmukh  10:42 am",
            "Fwd: Booking confirmed - Karnataka Express 12627, Pune to Bengaluru, Saturday 17 October 2026, departs 07:20 and arrives 21:05 next day.",
            "",
            "Passenger 1: Meera Iyer, 35 F",
            "Class: 3AC     Coach B2     Berth 41 Lower",
            "Boarding: Pune Junction (PUNE)",
            "Destination: KSR Bengaluru (SBC)",
            "",
            "PNR 4521897650   Transaction ID 100004417722319",
            "Ticket fare Rs 1,845.00",
            "Reservation and superfast charge Rs 100.00",
            "Catering and GST Rs 200.00",
            "Total fare Rs 2,145.00 paid by UPI on 03 Oct 2026 at 09:14 pm",
            "",
            "Rohan Deshmukh  10:43 am",
            "Please carry a photo ID, the chart is prepared 4 hours before departure. Cancellation up to 48 hours before departure refunds Rs 1,645.00.",
            "",
            "Meera Iyer  10:51 am",
            "Thanks. Is the booking under my name? Send me the PNR again so that I can save it with the other tickets.",
            "",
            "Rohan Deshmukh  10:52 am",
            "Yes it is under your name. The PNR is 4521897650 and the helpline for the train is 139. Reach the platform by 06:45.",
            "",
            "Meera Iyer  10:55 am",
            "Great. Did you also book the return? I need to be back in Pune before the 25th for the audit.",
            "",
            "Rohan Deshmukh  10:57 am",
            "Not yet. The return is Sunday 25 October, train 12628, departs 15:10. I will book it tonight and send you the details.",
            "",
            "Meera Iyer  10:58 am",
            "Please book the same coach if you can, and ask for the lower berth for my mother, she cannot climb.",
        )
        val lines = raw.flatMap { if (it.isEmpty()) listOf("") else wrap(it, 36) }
        facts["train.anchor"] = "Karnataka Express 12627"
        facts["pnr"] = "4521897650"
        facts["pnr.anchor"] = "PNR 4521897650"
        facts["fare.anchor"] = "Total fare Rs 2,145.00"
        facts["refund.anchor"] = "refunds Rs 1,645.00"
        return Built(lines, facts)
    }
}
