package com.memoryvault.app.quality

import java.util.Locale

/** The long clause-based documents of the long-document set: the insurance schedule, the rental agreement, and the notices. */

internal class InsuranceSpec(
    val year: Int, val policyNo: String, val from: String, val to: String, val issued: String, val receipt: String,
    val sumInsured: Long, val basePremium: Long, val pedMonths: Int, val specifiedMonths: Int, val cataract: Long,
    val copayPct: Int, val nominee: String, val nomineeRelation: String, val tpaPhone: String, val customerId: String,
    val lithotripsy: Long, val dialysis: Long,
)

internal object InsuranceSchedules {

    fun build(s: InsuranceSpec): Built {
        val facts = LinkedHashMap<String, String>()
        val gst = s.basePremium * 18 / 100
        val total = s.basePremium + gst
        val lines = ArrayList<String>()
        fun paragraph(text: String) { lines += wrap(text, 84) }
        lines += listOf(
            "HEALTHFIRST GENERAL INSURANCE COMPANY LIMITED",
            "Registered office: 21 Mint Street, Chennai 600079   IRDAI registration no. 154   CIN: U66030TN2008PLC067219",
            "FAMILY FLOATER HEALTH INSURANCE - POLICY SCHEDULE ${s.year}",
            "",
            "SECTION 1 - POLICY DETAILS",
            "Policy number: ${s.policyNo}",
            "Product: HealthFirst Optima Family Floater (UIN HFIHLIP25011V012526)",
            "Policy period: from ${s.from} 00:00 hours to ${s.to} midnight",
            "Date of issue: ${s.issued}   Issuing office: Chennai Anna Salai (branch code 4417)",
            "Policyholder: Meera Iyer   Address: Flat 402, Lakeview Residency, 3rd Cross, Indiranagar, Bengaluru 560038",
            "Mobile: 98450 31276   E-mail: meera.iyer@mailbox.example   Customer ID: ${s.customerId}",
            "",
            "SECTION 2 - INSURED PERSONS",
            "Member ID | Name | Relationship | Date of birth",
            "HFM-4821-001 | Meera Iyer | Self | 14 Mar 1989",
            "HFM-4821-002 | Rahul Iyer | Spouse | 02 Aug 1986",
            "HFM-4821-003 | Kavya Iyer | Daughter | 19 Jan 2016",
            "",
            "SECTION 3 - SUM INSURED AND PREMIUM",
            "Basic sum insured (one floater for all insured persons): Rs ${Money.whole(s.sumInsured)}",
            "No claim bonus: 10% of the basic sum insured for every claim-free year, up to 50%.",
            "Basic premium: Rs ${Money.inr(s.basePremium)}   GST at 18%: Rs ${Money.inr(gst)}",
            "Total premium payable (including GST): Rs ${Money.inr(total)}",
            "Premium received on ${s.issued} by UPI, receipt no. ${s.receipt}.",
            "",
            "SECTION 4 - WAITING PERIODS",
        )
        paragraph("4.1 Initial waiting period: no claim is payable for any illness during the first 30 days from the policy start date, except for claims arising from an accident.")
        paragraph("4.2 Pre-existing diseases: a disease or condition that was diagnosed, or for which advice or treatment was received, within 48 months before the first policy is covered only after a continuous waiting period of ${s.pedMonths} months from the first inception date of cover with the company.")
        paragraph("4.3 Specified diseases and procedures (hernia, cataract, joint replacement, hysterectomy, sinusitis, kidney stones and the others listed in Annexure B): a waiting period of ${s.specifiedMonths} months of continuous cover applies.")
        paragraph("4.4 Maternity expenses, including the expenses of normal delivery and caesarean section, are not covered under this plan; see exclusion 7.11. No waiting period for maternity is defined in this plan.")
        lines += listOf("", "SECTION 5 - BENEFITS AND SUB-LIMITS", "Benefit | Limit per policy year")
        lines += listOf(
            "Room rent (single private AC room) | 1% of the basic sum insured per day",
            "Intensive care unit | 2% of the basic sum insured per day",
            "Pre-hospitalisation expenses | up to 60 days before admission",
            "Post-hospitalisation expenses | up to 90 days after discharge",
            "Road ambulance | Rs 2,500 per hospitalisation",
            "Cataract surgery | limited to Rs ${Money.whole(s.cataract)} per eye",
            "AYUSH treatment in a network AYUSH hospital | up to the basic sum insured",
            "Domiciliary hospitalisation | up to 20% of the basic sum insured",
            "Organ donor expenses | up to Rs 1,00,000",
            "Day care procedures | 540 listed procedures covered in full",
            "Annual health check-up | Rs 5,000 per insured person after two claim-free years",
            "Dental treatment | not covered unless required because of an accident",
            "Bariatric surgery | not covered",
        )
        paragraph("5.1 Co-payment: a co-payment of ${s.copayPct}% applies to every claim of an insured person aged 61 years and above on the date of admission. The co-payment is calculated on the amount admissible after all other limits.")
        paragraph("5.2 Room rent proportion: if the insured person occupies a room with a rent higher than the limit above, all related expenses are reduced in the same proportion, except the cost of medicines, implants and consumables.")
        lines += listOf("", "SECTION 6 - GENERAL CONDITIONS")
        paragraph("6.1 Disclosure: the policy is issued on the basis of the proposal form and declaration. Any misrepresentation or non-disclosure of a material fact may make the policy void, subject to the moratorium after 60 months of continuous cover.")
        paragraph("6.2 Notice of claim: intimation of a planned hospitalisation must reach the company or the third party administrator at least 48 hours before admission, and of an emergency admission within 24 hours after admission.")
        paragraph("6.3 Documents: the claim form, the original discharge summary, the final hospital bill with a break-up, the pharmacy bills with prescriptions, investigation reports and the photo identity of the patient must be submitted within 30 days of discharge.")
        paragraph("6.4 Cashless facility: is available at network hospitals on prior authorisation. In case of a reimbursement claim the company will settle within 15 days of receiving the last necessary document.")
        paragraph("6.5 Renewal: the policy is renewable for life on payment of premium by the due date. A grace period of 30 days is allowed, during which the continuity of cover and waiting periods is not lost, but claims during the grace period are not payable.")
        paragraph("6.6 Portability and migration: the insured may apply to port the policy to another insurer at least 45 days and not more than 60 days before the renewal date, and the credit for waiting periods is limited to the sum insured of this policy.")
        paragraph("6.7 Cancellation: the policyholder may cancel the policy by written notice. The premium is refunded for the unexpired period at the short-period rates if there has been no claim, and no refund is made after a claim.")
        paragraph("6.8 Change of address, telephone number or e-mail must be notified to the company in writing so that notices reach the policyholder. Notices sent to the last address on record are deemed served.")
        paragraph("6.9 Fraud: if any claim is made fraudulently, or if fraudulent means or devices are used to obtain any benefit, all benefits under the claim are forfeited and the company may cancel the policy.")
        paragraph("6.10 Arbitration is not required; any dispute is first referred to the grievance cell and, if unresolved, may be taken to the Insurance Ombudsman or to a court of competent jurisdiction.")
        lines += listOf("", "SECTION 7 - EXCLUSIONS")
        paragraph("7.1 Expenses for investigation or evaluation that do not require hospitalisation, unless they are part of the treatment of an admitted patient.")
        paragraph("7.2 Treatment for obesity and weight control, cosmetic or plastic surgery except for reconstruction after an accident or cancer.")
        paragraph("7.3 Congenital external diseases or defects, and any treatment of infertility, assisted reproduction, sterility and its complications.")
        paragraph("7.4 War, invasion, acts of foreign enemies, nuclear weapons or radiation, and injury arising from participation in a criminal act.")
        paragraph("7.5 Injury or illness caused by the use of alcohol, intoxicants or drugs not prescribed by a medical practitioner.")
        paragraph("7.6 Adventure and hazardous sports such as mountaineering, bungee jumping, paragliding and scuba diving.")
        paragraph("7.7 Treatment outside India, and treatment by a person who is not a registered medical practitioner.")
        paragraph("7.8 Vitamins, tonics, supplements and health foods, unless prescribed as part of in-patient treatment.")
        paragraph("7.9 Hearing aids, spectacles, contact lenses, walking aids, wheelchairs, crutches, and the cost of diapers and gloves.")
        paragraph("7.10 Hospitalisation primarily for rest cure, rehabilitation, or custodial or convalescence care.")
        paragraph("7.11 Maternity expenses, including voluntary termination of pregnancy during the first 12 weeks, and complications of pregnancy except ectopic pregnancy.")
        paragraph("7.12 Stem cell therapy, growth hormone therapy, gene therapy and treatments that are not approved by the national medical authority.")
        lines += listOf("", "SECTION 8 - HOW TO CLAIM")
        paragraph("8.1 For cashless treatment call the helpline ${s.tpaPhone} or use the HealthFirst app to send the pre-authorisation request from the hospital. Show the health card and a photo identity at the network hospital help desk.")
        paragraph("8.2 For reimbursement send the documents listed in 6.3 to the claims department, HealthFirst General Insurance, 21 Mint Street, Chennai 600079, or upload them in the app.")
        paragraph("8.3 The company will acknowledge the claim in 3 working days, call for any further document once, and communicate the decision in writing with reasons if a claim is rejected or reduced.")
        lines += listOf("", "SECTION 9 - GRIEVANCES")
        paragraph("9.1 Write to grievance.cell@healthfirst.example or call 1800 200 5566. If you are not satisfied with the reply within 15 days you may approach the Insurance Ombudsman, Chennai office, 3rd Floor, Fatima Akhtar Court, Anna Salai, Chennai 600006.")
        lines += listOf(
            "", "SECTION 10 - SOME NETWORK HOSPITALS IN BENGALURU", "Hospital | Area | Phone",
            "Narayana Heart Care | Bommasandra | 080 4120 1100",
            "Manipal Hospital Old Airport Road | Kodihalli | 080 2502 4444",
            "Apollo Hospitals Bannerghatta | Bannerghatta Road | 080 4304 0304",
            "Fortis Hospital Cunningham Road | Cunningham Road | 080 6621 4444",
            "Columbia Asia Hebbal | Hebbal | 080 3989 0000",
            "Sakra World Hospital | Marathahalli | 080 4969 4969",
            "Aster CMI Hospital | Hebbal | 080 4342 0100",
            "Cloudnine Hospital | Old Airport Road | 080 4684 9999",
            "St Johns Medical College Hospital | Koramangala | 080 2206 5000",
            "Sagar Hospitals | Jayanagar | 080 4255 6666",
            "The complete list of more than 9,000 network hospitals is in the app and on the HealthFirst website.",
            "",
            "ANNEXURE A - PACKAGE RATES FOR DAY CARE PROCEDURES IN NETWORK HOSPITALS",
            "Code | Procedure | Package rate Rs | Stay hours",
        )
        val rng = Rng(s.year.toLong())
        val procedures = listOf(
            "Cataract with intraocular lens", "Dialysis session", "Chemotherapy cycle", "Coronary angiography", "Lithotripsy",
            "Tonsillectomy", "Hernia repair, laparoscopic", "Arthroscopy knee", "Colonoscopy with biopsy", "Cystoscopy",
            "Hysteroscopy", "Radiotherapy fraction", "Fracture fixation, minor", "Endoscopy upper GI", "Varicose vein ablation",
        )
        for (i in 0 until 54) {
            val name = procedures[i % procedures.size] + if (i >= procedures.size) " variant ${i / procedures.size + 1}" else ""
            lines += when (i) {
                30 -> "DC-2417 | Lithotripsy renal calculus | ${Money.whole(s.lithotripsy)}.00 | 6"
                41 -> "DC-2418 | Haemodialysis session | ${Money.whole(s.dialysis)}.00 | 4"
                else -> "DC-${1100 + i * 7} | $name | ${Money.whole(rng.int(8, 160) * 500L)}.00 | ${rng.int(2, 12)}"
            }
        }
        lines += listOf(
            "",
            "SECTION 11 - NOMINEE AND DECLARATION",
            "Nominee name: ${s.nominee}   Relationship to the policyholder: ${s.nomineeRelation}   Share: 100%",
            "I declare that the details given in the proposal form are true and complete, and I have read and understood the terms of this schedule.",
            "Authorised signatory: R. Venkataraman, Senior Manager, Chennai Anna Salai   Place: Chennai   Date: ${s.issued}",
        )
        facts["policyNo"] = s.policyNo
        facts["policyNo.anchor"] = "Policy number: ${s.policyNo}"
        facts["sumInsured"] = Money.whole(s.sumInsured)
        facts["sumInsured.anchor"] = "Basic sum insured (one floater for all insured persons): Rs ${Money.whole(s.sumInsured)}"
        facts["premium"] = Money.inr(total)
        facts["premium.anchor"] = "Total premium payable (including GST): Rs ${Money.inr(total)}"
        facts["ped"] = s.pedMonths.toString()
        facts["ped.anchor"] = "a continuous waiting period of ${s.pedMonths} months"
        facts["cataract"] = Money.whole(s.cataract)
        facts["cataract.anchor"] = "limited to Rs ${Money.whole(s.cataract)} per eye"
        facts["copay.anchor"] = "a co-payment of ${s.copayPct}% applies"
        facts["nominee.anchor"] = "Nominee name: ${s.nominee}"
        facts["receipt.anchor"] = "receipt no. ${s.receipt}"
        facts["litho"] = Money.whole(s.lithotripsy)
        facts["litho.anchor"] = "Lithotripsy renal calculus | ${Money.whole(s.lithotripsy)}.00"
        facts["dialysis"] = Money.whole(s.dialysis)
        facts["dialysis.anchor"] = "Haemodialysis session | ${Money.whole(s.dialysis)}.00"
        return Built(lines, facts)
    }
}

internal class RentalSpec(
    val year: Int, val date: String, val start: String, val end: String, val rent: Long, val rentWords: String,
    val deposit: Long, val lockIn: Int, val notice: String, val escalation: Int, val painting: Long, val parking: Long,
    val stamp: String, val registration: String, val witness1: String, val witness2: String,
)

internal object RentalAgreements {

    fun build(s: RentalSpec): Built {
        val facts = LinkedHashMap<String, String>()
        val lines = ArrayList<String>()
        fun paragraph(text: String) { lines += wrap(text, 84) }
        var n = 0
        fun clause(title: String, body: String) {
            n++
            lines += ""
            lines += "$n. $title"
            paragraph(body)
        }
        lines += listOf("RESIDENTIAL LEASE AGREEMENT", "")
        paragraph("THIS AGREEMENT OF LEASE is made on ${s.date} at Bengaluru BETWEEN Mr. Arjun Sharma, son of Mr. Mohan Sharma, aged 52 years, residing at 18 Palm Grove, HSR Layout, Bengaluru 560102 (hereinafter called the Owner, which expression includes his heirs, successors and assigns) of the ONE PART AND Ms. Meera Iyer, daughter of Mr. Ramesh Iyer, aged 37 years, presently residing at Flat 402, Lakeview Residency, Bengaluru 560038 (hereinafter called the Tenant, which expression includes her heirs and permitted assigns) of the OTHER PART.")
        paragraph("WHEREAS the Owner is the absolute owner of Flat no. 402 on the fourth floor of Lakeview Residency, 3rd Cross, Indiranagar, Bengaluru 560038, admeasuring 1,150 square feet of super built-up area, together with one covered car parking slot (the premises, described in Schedule I), and the Tenant has approached the Owner to take the premises on rent for residential use. NOW THIS AGREEMENT WITNESSETH AS FOLLOWS:")
        clause("TERM", "The tenancy shall be for a period of eleven (11) months commencing on ${s.start} and ending on ${s.end}, renewable by mutual written consent on terms to be agreed not later than sixty (60) days before the expiry.")
        clause("RENT", "The Tenant shall pay a monthly rent of Rs ${Money.whole(s.rent)} (Rupees ${s.rentWords} only), exclusive of electricity, water, gas and internet charges, on or before the 5th day of every English calendar month, in advance.")
        clause("MODE OF PAYMENT", "Rent shall be paid by bank transfer to the Owner's savings account with Northfield Bank, Indiranagar branch. No cash payment shall be made. The Owner shall issue a receipt by e-mail within three (3) days, and shall furnish the PAN and other particulars needed for the Tenant to claim house rent allowance.")
        clause("SECURITY DEPOSIT", "The Tenant has paid an interest-free refundable security deposit of Rs ${Money.whole(s.deposit)} on the signing of this Agreement, receipt of which the Owner acknowledges. The security deposit shall not be adjusted by the Tenant against the rent during the tenancy.")
        clause("REFUND OF DEPOSIT", "The Owner shall refund the security deposit within thirty (30) days of the Tenant handing back vacant possession, after deducting only unpaid rent, unpaid utility dues and the cost of damage beyond normal wear and tear, each supported by a bill or a written estimate.")
        clause("LOCK-IN", "Neither party may terminate this Agreement during the lock-in period of ${s.lockIn} months from the commencement date. If the Tenant vacates during the lock-in period, the Tenant shall pay the rent for the balance of that period.")
        clause("NOTICE", "After the lock-in period either party may terminate this Agreement by giving ${s.notice} written notice to the other. Rent is payable up to the date of vacating or the end of the notice period, whichever is later.")
        clause("ESCALATION", "On renewal the monthly rent shall increase by ${s.escalation}% per annum over the rent then payable, unless the parties agree otherwise in writing before the renewal.")
        clause("USE OF PREMISES", "The premises shall be used only for residential purposes by the Tenant and the Tenant's immediate family, being not more than four persons, and not for any commercial, religious or unlawful activity or any activity that causes a nuisance to the neighbours.")
        clause("UTILITIES", "The Tenant shall pay for electricity as per the sub-meter reading at the tariff of Sunrise Power Company, water charges as billed by the association, piped gas, internet and cable charges, directly or to the Owner on production of the bill, within seven (7) days of receipt.")
        clause("ASSOCIATION CHARGES", "Maintenance charges, sinking fund, property tax and any levy raised by the Lakeview Residency Owners' Association shall be borne by the Owner. The Tenant is not liable for any such charge, except for damage caused by the Tenant or the Tenant's guests.")
        clause("MINOR REPAIRS", "The Tenant shall bear the cost of minor repairs up to Rs 1,500 per incident, including replacement of bulbs, taps, washers, door handles and fuses, and shall keep the premises clean and in good condition.")
        clause("MAJOR REPAIRS", "Structural repairs, seepage, plumbing faults and electrical wiring faults that are not caused by the Tenant shall be repaired by the Owner within fifteen (15) days of a written notice from the Tenant.")
        clause("ALTERATIONS", "The Tenant shall not make structural alterations, drill into load-bearing walls, install the outdoor unit of an air-conditioner without the Owner's consent, or change any lock without giving a duplicate key to the Owner.")
        clause("SUBLETTING", "The Tenant shall not sublet, assign, license or part with possession of the premises or any part of them to any person, and shall not use the premises as a paying guest accommodation.")
        clause("INSPECTION", "The Owner or the Owner's representative may inspect the premises once a month between 10 am and 6 pm on giving twenty-four (24) hours' notice, and at any time in an emergency such as fire, flooding or a gas leak.")
        clause("GUESTS AND PETS", "Guests may stay for up to fifteen (15) consecutive days. One domestic pet is permitted, subject to the bye-laws of the association, and the Tenant is responsible for any nuisance or damage caused by it.")
        clause("PARKING", "One covered car parking slot, numbered B-17, is provided with the premises for a monthly charge of Rs ${Money.whole(s.parking)}, payable with the rent. No other vehicle may be parked in the common area.")
        clause("FIXTURES AND FITTINGS", "The fixtures, fittings and appliances listed in Schedule II are handed over in good working condition and shall be returned in the same condition, normal wear and tear excepted.")
        clause("REPAINTING", "At the end of the tenancy the Owner may deduct Rs ${Money.whole(s.painting)} towards the repainting of the premises, in place of an itemised claim, if the walls are marked beyond normal wear and tear.")
        clause("DEFAULT", "If the rent is in arrears for more than fifteen (15) days after the due date, the Owner may give seven (7) days' notice to pay, and if the arrears are not paid the Owner may terminate this Agreement and take possession in accordance with law.")
        clause("TERMINATION FOR BREACH", "Either party may terminate this Agreement at once on written notice if the other commits a material breach that is not cured within thirty (30) days of a notice describing the breach.")
        clause("HANDING BACK", "On expiry or termination the Tenant shall hand back vacant possession with all keys, access cards and the fixtures in Schedule II, and the parties shall sign a handover note recording the meter readings and the condition of the premises.")
        clause("POLICE VERIFICATION", "The Tenant shall furnish a photograph, proof of identity and address and a reference, and shall cooperate with the tenant verification by the local police station as required by law.")
        clause("INDEMNITY", "The Tenant shall indemnify the Owner against claims arising from the Tenant's use of the premises, including damage to neighbouring flats or injury to third parties caused by the Tenant's negligence.")
        clause("FORCE MAJEURE", "Neither party is liable for a failure to perform caused by an event beyond reasonable control, including natural disaster, epidemic, government order or strike, for the duration of that event.")
        clause("STAMP DUTY AND REGISTRATION", "The stamp duty and registration charges of this Agreement are borne equally by the parties. This Agreement has been executed on stamp paper no. ${s.stamp} and registered with the Sub-Registrar, Indiranagar, under registration no. ${s.registration}.")
        clause("NOTICES", "Notices shall be in writing and sent to the addresses above by registered post, courier or e-mail with a delivery confirmation, and are deemed received three (3) days after posting.")
        clause("GOVERNING LAW", "This Agreement is governed by the laws of India. The courts at Bengaluru shall have exclusive jurisdiction. The parties shall first try to settle a dispute by mediation within thirty (30) days.")
        clause("ENTIRE AGREEMENT", "This Agreement is the entire understanding between the parties and replaces all earlier discussions. It may be amended only by a document signed by both parties.")
        lines += listOf(
            "", "SCHEDULE I - THE PREMISES",
            "Flat no. 402, fourth floor, Lakeview Residency, 3rd Cross, Indiranagar, Bengaluru 560038, with covered parking slot B-17.",
            "Boundaries: north - 3rd Cross road; south - Block C; east - open court; west - Block A.",
            "", "SCHEDULE II - FIXTURES AND APPLIANCES", "Item | Quantity | Condition",
            "Split air-conditioner 1.5 ton, master bedroom | 1 | Good",
            "Split air-conditioner 1.5 ton, second bedroom | 1 | Good",
            "Ceiling fans | 6 | Good",
            "Tube lights and LED panels | 14 | Good",
            "Modular kitchen with chimney and hob | 1 | Good",
            "Water purifier | 1 | Good",
            "Geyser 15 litre | 2 | Good",
            "Wardrobes, bedrooms | 3 | Good",
            "Sofa set 3+1+1 | 1 | Good",
            "Queen size bed with mattress | 2 | Good",
            "Washing machine, front load | 1 | Good",
            "Refrigerator 260 litre | 1 | Good",
            "Curtains and rods | 9 | Good",
            "Door keys | 8 | Handed over",
            "Access cards | 3 | Handed over",
            "",
            "",
            "SCHEDULE III - RENT AND PARKING SCHEDULE",
            "No | Due date | Rent Rs | Parking Rs | Total Rs",
        )
        for (k in 0 until 11) {
            val due = listOf("05 Nov", "05 Dec", "05 Jan", "05 Feb", "05 Mar", "05 Apr", "05 May", "05 Jun", "05 Jul", "05 Aug", "05 Sep")[k]
            val year = if (k < 2) s.year else s.year + 1
            lines += "${k + 1} | $due $year | ${Money.whole(s.rent)}.00 | ${Money.whole(s.parking)}.00 | ${Money.whole(s.rent + s.parking)}.00"
        }
        val rng = Rng(s.year * 7L)
        val fridge = "FL${rng.digitsNoZero(9)}"
        val washer = "AS-${rng.digitsNoZero(8)}"
        val purifier = "PF${rng.digitsNoZero(9)}"
        facts["fridge"] = fridge
        facts["fridge.anchor"] = "Refrigerator 260 litre | Frostline | $fridge"
        facts["washer"] = washer
        facts["washer.anchor"] = "Washing machine front load | Aquaspin | $washer"
        facts["purifier"] = purifier
        facts["purifier.anchor"] = "Water purifier | Pureflow | $purifier"
        lines += listOf(
            "",
            "SCHEDULE IV - CONDITION AND METER READINGS AT HANDOVER",
            "Electricity sub-meter reading: ${rng.digitsNoZero(5)} kWh   Water meter reading: ${rng.digitsNoZero(5)} kL   Gas cylinder regulator no: GR-${rng.digitsNoZero(7)}",
            "Master bedroom: walls clean, one small mark near the window; wardrobe handle loose on the left door.",
            "Second bedroom: walls clean; ceiling fan regulator replaced on ${s.date}; window latch needs oiling.",
            "Living room: sofa fabric in good condition; television unit not included; curtain rod bracket repaired.",
            "Kitchen: chimney filter cleaned; hob burners tested; sink tap leak repaired on ${s.date}.",
            "Bathrooms: both geysers tested; one tile cracked in the common bathroom, existing before handover.",
            "",
            "SCHEDULE V - APPLIANCE SERIAL NUMBERS",
            "Appliance | Make | Serial number",
            "Split air-conditioner, master bedroom | Coolwind | CW-${rng.digitsNoZero(8)}",
            "Split air-conditioner, second bedroom | Coolwind | CW-${rng.digitsNoZero(8)}",
            "Refrigerator 260 litre | Frostline | $fridge",
            "Washing machine front load | Aquaspin | $washer",
            "Water purifier | Pureflow | $purifier",
            "Geyser 15 litre, master bathroom | Heatwave | HW-${rng.digitsNoZero(7)}",
            "Geyser 15 litre, common bathroom | Heatwave | HW-${rng.digitsNoZero(7)}",
            "Chimney | Airclean | AC${rng.digitsNoZero(9)}",
            "Hob four burner | Flamex | FX-${rng.digitsNoZero(8)}",
            "",
            "IN WITNESS WHEREOF the parties have signed this Agreement on the day, month and year first above written.",
            "SIGNED by the Owner: Arjun Sharma   PAN: AKQPS4418M",
            "SIGNED by the Tenant: Meera Iyer   PAN: BWZPI6290K",
            "Witness 1: ${s.witness1}   Witness 2: ${s.witness2}",
        )
        facts["date.anchor"] = "THIS AGREEMENT OF LEASE is made on ${s.date}"
        facts["rent"] = Money.whole(s.rent)
        facts["rent.anchor"] = "a monthly rent of Rs ${Money.whole(s.rent)}"
        facts["deposit"] = Money.whole(s.deposit)
        facts["deposit.anchor"] = "refundable security deposit of Rs ${Money.whole(s.deposit)}"
        facts["lockIn.anchor"] = "lock-in period of ${s.lockIn} months"
        facts["notice.anchor"] = "by giving ${s.notice} written notice"
        facts["escalation.anchor"] = "increase by ${s.escalation}% per annum"
        facts["painting"] = Money.whole(s.painting)
        facts["painting.anchor"] = "deduct Rs ${Money.whole(s.painting)} towards the repainting"
        facts["parking"] = Money.whole(s.parking)
        facts["parking.anchor"] = "monthly charge of Rs ${Money.whole(s.parking)}"
        facts["registration.anchor"] = "registration no. ${s.registration}"
        facts["registration"] = s.registration
        facts["stamp.anchor"] = "stamp paper no. ${s.stamp}"
        return Built(lines, facts)
    }
}

internal object HindiNotice {
    /** A Hindi electricity notice, wrapped to a phone-scan width (about 30 characters per line). */
    fun build(): Built {
        val facts = LinkedHashMap<String, String>()
        val raw = listOf(
            "विद्युत वितरण निगम, पुणे ग्रामीण मंडल",
            "बकाया बिल की अंतिम सूचना",
            "सूचना क्रमांक: वि.नि./पुणे/2026/3187    दिनांक: 12 सितंबर 2026",
            "उपभोक्ता क्रमांक: 7731 4420 58",
            "उपभोक्ता का नाम: श्रीमती सुनीता कुलकर्णी",
            "पता: फ्लैट 12, गंगा अपार्टमेंट, कोथरूड, पुणे 411038",
            "मीटर क्रमांक: MH-5521-90871",
            "बिल अवधि: जुलाई 2026 एवं अगस्त 2026",
            "कुल बकाया राशि: रुपये 4,872.40",
            "भुगतान की अंतिम तिथि: 25 सितंबर 2026",
            "बिल का विवरण: जुलाई 2026 का बिल रुपये 2,310.15 तथा अगस्त 2026 का बिल रुपये 2,562.25।",
            "महोदया, आपके विद्युत खाते में जुलाई और अगस्त माह के बिल की राशि अभी तक जमा नहीं हुई है। निगम द्वारा भेजे गए पिछले दो स्मरण पत्रों के बाद भी भुगतान प्राप्त नहीं हुआ है।",
            "यदि उपरोक्त राशि अंतिम तिथि तक जमा नहीं की गई तो बिना किसी अन्य पूर्व सूचना के आपका बिजली कनेक्शन काट दिया जाएगा।",
            "भुगतान आप निगम के मोबाइल ऐप, यूपीआई, नेट बैंकिंग या नजदीकी संग्रह केंद्र पर कर सकते हैं। नकद भुगतान केवल कार्यालय समय में स्वीकार किया जाएगा।",
            "विलंब से भुगतान पर प्रति माह 1.25 प्रतिशत की दर से विलंब शुल्क लगाया जाएगा।",
            "छत पर सौर ऊर्जा संयंत्र लगवाने वाले उपभोक्ताओं को निगम की योजना के अंतर्गत अनुदान और नेट मीटरिंग की सुविधा दी जाती है। अधिक जानकारी के लिए उप-विभाग कार्यालय से संपर्क करें।",
            "मीटर की रीडिंग हर माह की पहली से पाँचवीं तारीख के बीच ली जाती है। यदि आपको रीडिंग में कोई त्रुटि लगे तो सात दिन के भीतर लिखित आपत्ति दर्ज कराएँ।",
            "कनेक्शन कटने की स्थिति में दोबारा कनेक्शन जोड़ने के लिए रुपये 450 पुनः संयोजन शुल्क देना होगा और बकाया राशि पूरी जमा करनी होगी।",
            "यदि आपने भुगतान कर दिया है तो कृपया रसीद की प्रति अपने उप-विभाग कार्यालय में दिखाकर इस सूचना की अनदेखी करें।",
            "किसी भी शिकायत के लिए कार्यालय समय में सहायक अभियंता, कोथरूड उप-विभाग से संपर्क करें। हेल्पलाइन: 1912 (24 घंटे)।",
            "यह सूचना कंप्यूटर द्वारा बनाई गई है और इस पर हस्ताक्षर की आवश्यकता नहीं है।",
            "कार्यपालक अभियंता, पुणे ग्रामीण मंडल",
        )
        val lines = raw.flatMap { wrap(it, 30) }
        facts["consumer.anchor"] = "उपभोक्ता क्रमांक: 7731 4420 58"
        facts["due.anchor"] = "रुपये 4,872.40"
        facts["last.anchor"] = "भुगतान की अंतिम तिथि: 25 सितंबर 2026"
        facts["reconnect.anchor"] = "रुपये 450 पुनः संयोजन शुल्क"
        return Built(lines, facts)
    }
}

internal object MixedNotice {
    /** A housing-society notice in English with the key figures in Hindi paragraphs (a plain text file). */
    fun build(): Built {
        val facts = LinkedHashMap<String, String>()
        val lines = ArrayList<String>()
        fun paragraph(text: String) { lines += wrap(text, 100) }
        lines += listOf(
            "HARMONY HEIGHTS CO-OPERATIVE HOUSING SOCIETY LTD.",
            "Regd. no. PUN/HSG/2009/1142    Kothrud, Pune 411038",
            "NOTICE NO. HH/2026-27/114          Date: 18 October 2026",
            "To all members / सभी सदस्यों के लिए",
            "Subject: Annual General Meeting and repair levy / वार्षिक आम सभा और मरम्मत शुल्क",
            "",
        )
        paragraph("1. The Annual General Meeting of the society will be held on Sunday, 8 November 2026 at 11:00 am in the clubhouse. The agenda includes the audited accounts for 2025-26, the budget for 2026-27, the appointment of the auditor and the election of two managing committee members.")
        paragraph("2. A member who wishes to propose a resolution must submit it in writing to the secretary before 1 November 2026. Members with dues pending for more than three months may attend but may not vote.")
        paragraph("3. Repairs: the managing committee has approved waterproofing of the terrace of all four wings and repainting of the staircases. The levy per flat and the last date for paying it are given in the Hindi paragraph below, as decided at the committee meeting of 10 October 2026.")
        lines += "सदस्यों से अनुरोध है कि छत की जलरोधी मरम्मत और सीढ़ियों की रंगाई के लिए प्रति फ्लैट रुपये 2,850 का मरम्मत शुल्क जमा करें। यह राशि 15 नवंबर 2026 तक सोसाइटी कार्यालय में या सोसाइटी के बैंक खाते में जमा की जा सकती है।"
        paragraph("4. Payment can be made by cheque in favour of Harmony Heights CHS Ltd., by UPI to the society account, or by bank transfer. Please write your flat number on the reference line. A receipt will be issued by the office within two working days.")
        paragraph("5. The overhead water tanks of all wings will be cleaned on Saturday, 24 October 2026 between 9 am and 3 pm. Water supply will be interrupted during this time. Please store water in advance.")
        lines += "पार्किंग के लिए नए स्टिकर 1 दिसंबर 2026 से लागू होंगे। प्रत्येक वाहन के लिए स्टिकर शुल्क रुपये 150 है, जो सोसाइटी कार्यालय में जमा करना होगा। बिना स्टिकर वाले वाहनों को परिसर में खड़ा करने की अनुमति नहीं होगी।"
        paragraph("6. Members are requested to update their mobile numbers and e-mail addresses at the society office before the meeting so that the minutes and notices reach them. The office is open from 10 am to 1 pm and from 5 pm to 7 pm on all days except Sunday.")
        paragraph("By order of the managing committee. Sd/- Secretary, Harmony Heights CHS Ltd. Contact the secretary on 98220 41177 or at harmony.heights@society.example.")
        facts["notice.anchor"] = "NOTICE NO. HH/2026-27/114"
        facts["agm.anchor"] = "Sunday, 8 November 2026 at 11:00 am"
        facts["levy.anchor"] = "प्रति फ्लैट रुपये 2,850 का मरम्मत शुल्क"
        facts["levyDate.anchor"] = "15 नवंबर 2026 तक"
        facts["sticker.anchor"] = "स्टिकर शुल्क रुपये 150"
        return Built(lines, facts)
    }
}
