package com.memoryvault.app.quality

import java.util.Random

/**
 * A third collection and question set, written after the first two had been used for design
 * decisions. It is for measurement only: results are reported, and nothing in the app is tuned
 * against it. Different domains, 41 items among 160 look-alikes, and about 225 questions: direct,
 * reworded, misspelled and one-word questions, 41 near-misses (a related item exists but not the
 * fact asked for) and 20 questions about things that are not saved at all.
 */
object Locked {

    private fun day(offset: Int) = Corpus.day(offset)

    private fun text(name: String, daysAgo: Int, line: String) = Doc(name, Kind.TEXT, daysAgo = daysAgo, lines = listOf(line))
    private fun image(name: String, daysAgo: Int, vararg lines: String) = Doc(name, Kind.IMAGE, daysAgo = daysAgo, lines = lines.toList())
    private fun pdf(name: String, daysAgo: Int, vararg lines: String) =
        Doc(name, Kind.PDF, daysAgo = daysAgo, lines = emptyList(), pdfPages = listOf(lines.toList()))

    val facts: List<Doc> = listOf(
        text("home_loan.txt", 40, "Home loan account HL-884210 with Axis Bank. EMI Rs 24,300 is debited on the 5th of every month. The loan tenure ends in March 2041."),
        text("gym.txt", 25, "Cult gym membership, annual plan Rs 14,999, valid till ${day(120)}. Trainer: Sameer."),
        pdf("health_policy.pdf", 30, "Star Health family floater policy SH-660021", "Sum insured Rs 10,00,000. Premium due ${day(55)}.", "Hospital helpline 1800 425 2255"),
        text("gas_bill.txt", 6, "Mahanagar Gas bill Rs 742 due ${day(5)}. Consumer number 1100234."),
        image("school_receipt.png", 20, "Delhi Public School fee receipt", "Student: Aarav Mehta, class 6B", "Paid Rs 32,000 on ${day(-20)}", "Receipt no 7741"),
        text("bike_service.txt", 33, "Royal Enfield Classic 350 service done at Heritage Motors. Next service at 12,000 km. Cost Rs 3,450."),
        pdf("blood_report.pdf", 28, "Blood test report, Metropolis Labs", "Hemoglobin 13.2 g/dL. Cholesterol 182 mg/dL.", "Vitamin D 21 ng/mL (low)"),
        image("prescription.png", 9, "Dr Meera Joshi, general physician", "Rx: Azithromycin 500 mg once daily for 3 days", "Paracetamol 650 mg if fever", "Follow up after 1 week"),
        pdf("train_ticket.pdf", 12, "IRCTC e-ticket. PNR 4521897650", "Train 12951 Mumbai Rajdhani, Mumbai Central to New Delhi", "Departure ${day(25)} at 16:35. Coach B2, berth 41"),
        image("cab_receipt.png", 1, "Ola ride receipt", "Pickup: Powai. Drop: BKC", "Fare Rs 418", "Driver rating 4.8"),
        text("design_invoice.txt", 15, "Invoice 2026-0431 from Bright Pixel Studio for logo design. Amount Rs 45,000 plus 18 percent GST. Due ${day(10)}."),
        text("home_wifi.txt", 70, "Home wifi: network Sharma_5G, password mango-sunset-42. The router admin password is different."),
        text("new_address.txt", 50, "My new address: Flat 1203, Palm Heights, Sector 18, Gurgaon 122015."),
        text("mom_medicines.txt", 80, "Mom's medicines: Telmisartan 40 mg in the morning, Calcium after lunch, Thyronorm 50 mcg on an empty stomach."),
        text("parents_anniversary.txt", 60, "Parents' anniversary on 14 February. Plan dinner at Olive."),
        text("dal_recipe.txt", 90, "Dal tadka: boil toor dal for 20 minutes, temper with cumin, garlic and red chilli, finish with ghee."),
        text("book_list.txt", 45, "Books to read: Atomic Habits, Deep Work, The Psychology of Money."),
        text("project_orion.txt", 8, "Project Orion kickoff meeting on ${day(7)} at 3 PM. Lead: Neha. Budget approved Rs 12 lakh. Risk: vendor delay."),
        text("job_interview.txt", 3, "Interview at Zeta Labs for senior engineer on ${day(4)} at 2:30 PM. Interviewer: Rahul Bansal. Prepare system design."),
        text("laptop_warranty.txt", 75, "Dell XPS 13 warranty expires ${day(200)}. Service tag 7FQ2K93. Support 1800 425 4026."),
        pdf("mutual_fund.pdf", 22, "SIP statement: Parag Parikh Flexi Cap", "Monthly SIP Rs 10,000. Current value Rs 3,42,615. Units 4,880"),
        text("rent_agreement.txt", 100, "Rental agreement for the flat in Pune: rent Rs 28,000, deposit Rs 1,00,000, 11 months from ${day(-100)}. Landlord Mr Joshi."),
        pdf("goa_flight.pdf", 14, "IndiGo 6E-2194 Bengaluru to Goa", "Departs ${day(40)} at 07:15. PNR K9L2PQ. Seat 14A"),
        image("concert_ticket.png", 11, "Coldplay Music of the Spheres, Ahmedabad", "${day(90)}", "Gate 4, Block C, Row 12, Seat 8"),
        text("teeth_cleaning.txt", 5, "Teeth cleaning with Dr Ritu Shah on ${day(14)} at 5 PM, Dental Arts, Indiranagar."),
        text("driving_licence.txt", 120, "Driving licence DL-0420110012345 valid till ${day(500)}. Blood group B+."),
        text("maid.txt", 55, "Maid Sunita comes at 8 AM, salary Rs 6,000, paid on the 1st of the month."),
        image("mall_parking.png", 0, "Phoenix Mall parking ticket", "Level P2, slot 118", "Entry 14:05"),
        pdf("salary_slip.pdf", 13, "Salary slip October, Infosys", "Basic Rs 60,000. HRA Rs 24,000. PF Rs 7,200", "Net pay Rs 84,150"),
        text("credit_card.txt", 7, "HDFC Regalia credit card ending 9034. Statement balance Rs 38,420. Minimum due Rs 1,921. Pay by ${day(8)}."),
        text("singapore_visa.txt", 6, "Singapore visa application ref SG-2210934 submitted on ${day(-6)}. Processing takes 5 working days."),
        text("cat_mimi.txt", 85, "Cat Mimi: 80 g wet food twice a day. Vet Dr Kulkarni, Paws Clinic. Vaccination due ${day(35)}."),
        text("aarav_party.txt", 18, "Aarav's birthday party on ${day(50)} at Fun City, 4 PM. 18 kids invited, cake from Theobroma."),
        text("pollution_certificate.txt", 65, "Pollution certificate for MH-12-AB-4455 valid till ${day(70)}."),
        text("society_maintenance.txt", 10, "Society maintenance Rs 3,800 per quarter, due ${day(18)}. Treasurer Mrs Kaur."),
        text("spanish_class.txt", 35, "Spanish class on Tuesdays and Thursdays at 7 PM with teacher Lucia, online, 12 weeks, fee Rs 9,000."),
        text("passport_details.txt", 110, "Passport number Z1234567, expires ${day(900)}, issued in Mumbai."),
        text("shopping_list.txt", 2, "Buy: oat milk, AA batteries, printer paper, birthday candles."),
        text("bike_insurance.txt", 42, "Bike insurance Digit policy D-33410, expires ${day(95)}, insured value Rs 78,000."),
        text("lecture_notes.txt", 38, "Lecture notes: gradient descent updates the weights opposite to the gradient; a learning rate that is too high causes divergence."),
        text("dad_gift_ideas.txt", 16, "Gift ideas for dad: leather wallet, fountain pen, a book on the Second World War."),
        image("upi_receipt.png", 2, "UPI payment to Fresh Basket", "Rs 1,236 on ${day(-2)}", "Ref 4401995532"),
    )

    /** Look-alike items that answer none of the questions. They never contain a phone number, an address, a rate or a name asked about. */
    fun distractors(count: Int): List<Doc> {
        val random = Random(3141)
        fun <T> pick(items: List<T>) = items[random.nextInt(items.size)]
        val shops = listOf("Daily Needs", "Urban Bakery", "Green Leaf Store", "Quick Mart", "Book Corner", "Tech Hub", "Corner Cafe")
        val subjects = listOf("quarterly review", "office seating", "travel policy", "vendor shortlist", "training plan", "website copy", "team offsite")
        val people = listOf("Ms Nair", "Mr Gupta", "Mrs Reddy", "Mr Sinha", "Ms Das", "Mr Kapoor")
        val chores = listOf("barber", "tailor", "car wash", "electrician", "carpenter", "tutor")
        val things = listOf("draft", "checklist", "schedule", "outline", "summary", "template")
        return (1..count).map { i ->
            val amount = "Rs ${300 + random.nextInt(9000)}"
            val offset = random.nextInt(70) - 15
            val (name, body) = when (i % 5) {
                0 -> "bill_$i.txt" to "Bill from ${pick(shops)}. Amount $amount. Due ${day(offset)}. Reference B-${20000 + i}."
                1 -> "notes_$i.txt" to "Notes from the ${pick(subjects)} meeting. Action: share the ${pick(things)} with ${pick(people)} by ${day(offset)}."
                2 -> "paid_$i.txt" to "Paid $amount at ${pick(shops)} on ${day(-random.nextInt(30))} by card."
                3 -> "visit_$i.txt" to "Visit from the ${pick(chores)} on ${day(offset)} at ${9 + random.nextInt(8)}:00."
                else -> "todo_$i.txt" to "Reminder: look at the ${pick(things)} from ${pick(shops)} before ${day(offset)}."
            }
            Doc(name, Kind.TEXT, daysAgo = 10 + random.nextInt(280), lines = listOf(body))
        }
    }

    val cases: List<Case> = buildList {
        fun q(question: String, doc: String, vararg any: String, category: String = "direct") =
            add(Case(question, category, docs = setOf(doc), any = any.toList()))

        fun miss(question: String, category: String = "nearmiss") = add(Case(question, category, notFound = true))

        // ---- direct questions, one or two per item ----
        q("what is my home loan EMI", "home_loan.txt", "24,300")
        q("which bank is my home loan with", "home_loan.txt", "axis")
        q("when does my home loan end", "home_loan.txt", "2041", "march")
        q("how much is my gym membership", "gym.txt", "14,999")
        q("when does my gym membership expire", "gym.txt", day(120).lowercase(), "120 days")
        q("who is my gym trainer", "gym.txt", "sameer")
        q("what is my health policy number", "health_policy.pdf", "sh-660021")
        q("what is the sum insured on my health insurance", "health_policy.pdf", "10,00,000")
        q("when is my health insurance premium due", "health_policy.pdf", day(55).lowercase(), "55 days")
        q("what is the hospital helpline number", "health_policy.pdf", "1800 425 2255")
        q("how much is the gas bill", "gas_bill.txt", "742")
        q("when is the gas bill due", "gas_bill.txt", day(5).lowercase(), "5 days")
        q("what is my gas consumer number", "gas_bill.txt", "1100234")
        q("how much did I pay for Aarav's school fees", "school_receipt.png", "32,000")
        q("what is the school fee receipt number", "school_receipt.png", "7741")
        q("which class is Aarav in", "school_receipt.png", "6b", "class 6")
        q("when is my bike's next service", "bike_service.txt", "12,000")
        q("where did I get my bike serviced", "bike_service.txt", "heritage motors")
        q("how much did the bike service cost", "bike_service.txt", "3,450")
        q("what is my hemoglobin", "blood_report.pdf", "13.2")
        q("what is my cholesterol level", "blood_report.pdf", "182")
        q("what is my vitamin D level", "blood_report.pdf", "21")
        q("which antibiotic was I prescribed", "prescription.png", "azithromycin")
        q("what should I take if I have a fever", "prescription.png", "paracetamol")
        q("when is the follow up with the doctor", "prescription.png", "1 week", "one week")
        q("what is my train PNR", "train_ticket.pdf", "4521897650")
        q("when does my Rajdhani train leave", "train_ticket.pdf", day(25).lowercase(), "16:35")
        q("which berth do I have on the train", "train_ticket.pdf", "41")
        q("how much was the Ola ride", "cab_receipt.png", "418")
        q("where did the cab pick me up", "cab_receipt.png", "powai")
        q("how much is the Bright Pixel invoice", "design_invoice.txt", "45,000")
        q("when is the design invoice due", "design_invoice.txt", day(10).lowercase(), "10 days")
        q("what is the home wifi password", "home_wifi.txt", "mango-sunset-42")
        q("what is the name of my home wifi network", "home_wifi.txt", "sharma_5g")
        q("what is my new address", "new_address.txt", "palm heights")
        q("which flat number do I live in", "new_address.txt", "1203")
        q("what is mom's morning medicine", "mom_medicines.txt", "telmisartan")
        q("which medicine does mom take on an empty stomach", "mom_medicines.txt", "thyronorm")
        q("when is my parents' anniversary", "parents_anniversary.txt", "14 february")
        q("where are we having the anniversary dinner", "parents_anniversary.txt", "olive")
        q("how long do I boil the dal", "dal_recipe.txt", "20 minutes")
        q("what do I finish the dal with", "dal_recipe.txt", "ghee")
        q("which books are on my reading list", "book_list.txt", "atomic habits", "deep work")
        q("when is the Project Orion kickoff", "project_orion.txt", day(7).lowercase(), "7 days", "3 pm")
        q("who leads Project Orion", "project_orion.txt", "neha")
        q("what is the Orion budget", "project_orion.txt", "12 lakh")
        q("when is my interview at Zeta Labs", "job_interview.txt", day(4).lowercase(), "4 days", "2:30")
        q("who is interviewing me", "job_interview.txt", "rahul bansal")
        q("when does my Dell laptop warranty end", "laptop_warranty.txt", day(200).lowercase(), "200 days")
        q("what is my laptop service tag", "laptop_warranty.txt", "7fq2k93")
        q("how much is my monthly SIP", "mutual_fund.pdf", "10,000")
        q("what is my mutual fund worth now", "mutual_fund.pdf", "3,42,615")
        q("how much is my rent", "rent_agreement.txt", "28,000")
        q("how much is the security deposit", "rent_agreement.txt", "1,00,000")
        q("who is my landlord", "rent_agreement.txt", "joshi")
        q("what is my flight number to Goa", "goa_flight.pdf", "6e-2194")
        q("what is my Goa flight PNR", "goa_flight.pdf", "k9l2pq")
        q("which seat do I have to Goa", "goa_flight.pdf", "14a")
        q("where is the Coldplay concert", "concert_ticket.png", "ahmedabad")
        q("which seat do I have at the concert", "concert_ticket.png", "seat 8", "row 12")
        q("when is my teeth cleaning", "teeth_cleaning.txt", day(14).lowercase(), "14 days", "5 pm")
        q("which clinic is my dental cleaning at", "teeth_cleaning.txt", "dental arts")
        q("what is my driving licence number", "driving_licence.txt", "dl-0420110012345")
        q("when does my driving licence expire", "driving_licence.txt", day(500).lowercase(), "500 days")
        q("what time does the maid come", "maid.txt", "8 am")
        q("how much do I pay the maid", "maid.txt", "6,000")
        q("which level did I park on at the mall", "mall_parking.png", "p2")
        q("what is my parking slot number", "mall_parking.png", "118")
        q("what is my net salary", "salary_slip.pdf", "84,150")
        q("how much is my PF deduction", "salary_slip.pdf", "7,200")
        q("what is my credit card statement balance", "credit_card.txt", "38,420")
        q("what is the minimum due on my credit card", "credit_card.txt", "1,921")
        q("when do I have to pay the credit card", "credit_card.txt", day(8).lowercase(), "8 days")
        q("what is my Singapore visa reference", "singapore_visa.txt", "sg-2210934")
        q("how long does the visa take", "singapore_visa.txt", "5 working days", "5 days")
        q("how much wet food does Mimi get", "cat_mimi.txt", "80")
        q("who is Mimi's vet", "cat_mimi.txt", "kulkarni")
        q("when is Mimi's vaccination due", "cat_mimi.txt", day(35).lowercase(), "35 days")
        q("where is Aarav's birthday party", "aarav_party.txt", "fun city")
        q("which bakery is the cake from", "aarav_party.txt", "theobroma")
        q("how many kids are coming to the party", "aarav_party.txt", "18")
        q("when does my pollution certificate expire", "pollution_certificate.txt", day(70).lowercase(), "70 days")
        q("how much is the society maintenance", "society_maintenance.txt", "3,800")
        q("who is the society treasurer", "society_maintenance.txt", "kaur")
        q("which days is my Spanish class", "spanish_class.txt", "tuesday")
        q("who teaches my Spanish class", "spanish_class.txt", "lucia")
        q("how much is the Spanish course fee", "spanish_class.txt", "9,000")
        q("what is my passport number", "passport_details.txt", "z1234567")
        q("when does my passport expire", "passport_details.txt", day(900).lowercase(), "900 days")
        q("what is on my shopping list", "shopping_list.txt", "oat milk", "batteries")
        q("when does my bike insurance expire", "bike_insurance.txt", day(95).lowercase(), "95 days")
        q("what is my bike insurance policy number", "bike_insurance.txt", "d-33410")
        q("what happens if the learning rate is too high", "lecture_notes.txt", "diverg")
        q("what gift ideas do I have for dad", "dad_gift_ideas.txt", "wallet", "pen")
        q("how much did I pay at Fresh Basket", "upi_receipt.png", "1,236")
        q("what is the UPI reference for Fresh Basket", "upi_receipt.png", "4401995532")

        // ---- the same facts without the document's own words ----
        q("how much do I still pay the bank every month for the flat", "home_loan.txt", "24,300", category = "reworded")
        q("who helps me work out at the fitness club", "gym.txt", "sameer", category = "reworded")
        q("what is the phone number to call from the hospital for my cover", "health_policy.pdf", "1800 425 2255", category = "reworded")
        q("what do I owe for cooking fuel", "gas_bill.txt", "742", category = "reworded")
        q("what did I hand over to my son's school", "school_receipt.png", "32,000", category = "reworded")
        q("how are my cholesterol numbers", "blood_report.pdf", "182", category = "reworded")
        q("which tablets should I swallow if I am feverish", "prescription.png", "paracetamol", category = "reworded")
        q("where do I sit on the overnight rail journey", "train_ticket.pdf", "b2", "41", category = "reworded")
        q("what did the freelance designer bill me", "design_invoice.txt", "45,000", category = "reworded")
        q("how do I get online at home", "home_wifi.txt", "mango-sunset-42", "sharma_5g", category = "reworded")
        q("where do I live now", "new_address.txt", "palm heights", "gurgaon", category = "reworded")
        q("what pills does my mother take for blood pressure", "mom_medicines.txt", "telmisartan", category = "reworded")
        q("how do I cook lentils", "dal_recipe.txt", "20 minutes", "tadka", category = "reworded")
        q("what should I read next", "book_list.txt", "atomic habits", "deep work", "psychology of money", category = "reworded")
        q("who is in charge of the Orion work", "project_orion.txt", "neha", category = "reworded")
        q("who will grill me at Zeta", "job_interview.txt", "rahul bansal", category = "reworded")
        q("how long is the cover on my notebook computer", "laptop_warranty.txt", day(200).lowercase(), "200 days", category = "reworded")
        q("how much have my investments grown to", "mutual_fund.pdf", "3,42,615", category = "reworded")
        q("how much do I hand to the owner of the flat each month", "rent_agreement.txt", "28,000", category = "reworded")
        q("where am I flying to on holiday", "goa_flight.pdf", "goa", category = "reworded")
        q("when is the gig I bought tickets for", "concert_ticket.png", day(90).lowercase(), "90 days", category = "reworded")
        q("when do I get my teeth looked at", "teeth_cleaning.txt", day(14).lowercase(), "14 days", category = "reworded")
        q("how long can I drive legally on this card", "driving_licence.txt", day(500).lowercase(), "500 days", category = "reworded")
        q("how much do I pay the lady who helps at home", "maid.txt", "6,000", category = "reworded")
        q("where did I leave the car at the shopping centre", "mall_parking.png", "p2", "118", category = "reworded")
        q("how much money reaches my account from work", "salary_slip.pdf", "84,150", category = "reworded")
        q("how much must I pay at minimum on my plastic", "credit_card.txt", "1,921", category = "reworded")
        q("who looks after my kitten's health", "cat_mimi.txt", "kulkarni", category = "reworded")
        q("which dessert shop is making the kids' cake", "aarav_party.txt", "theobroma", category = "reworded")
        q("what is the building's quarterly charge", "society_maintenance.txt", "3,800", category = "reworded")
        q("which language am I learning", "spanish_class.txt", "spanish", category = "reworded")
        q("when does my travel document stop being valid", "passport_details.txt", day(900).lowercase(), "900 days", category = "reworded")
        q("what groceries do I need", "shopping_list.txt", "oat milk", "batteries", "paper", category = "reworded")
        q("when does my motorcycle cover end", "bike_insurance.txt", day(95).lowercase(), "95 days", category = "reworded")
        q("what should I get my father", "dad_gift_ideas.txt", "wallet", "pen", category = "reworded")

        // ---- messy: typos, shouting, one word ----
        add(Case("whats my gym trainrs name", "messy", docs = setOf("gym.txt"), any = listOf("sameer")))
        add(Case("WHEN IS MY TRAIN", "messy", docs = setOf("train_ticket.pdf"), any = listOf(day(25).lowercase(), "16:35", "25 days")))
        add(Case("passport", "messy", docs = setOf("passport_details.txt"), any = listOf("z1234567", day(900).lowercase())))
        add(Case("wifi pasword", "messy", docs = setOf("home_wifi.txt"), any = listOf("mango-sunset-42")))
        add(Case("EMI", "messy", docs = setOf("home_loan.txt"), any = listOf("24,300")))
        add(Case("hemoglobin??", "messy", docs = setOf("blood_report.pdf"), any = listOf("13.2")))
        add(Case("when is the intervew", "messy", docs = setOf("job_interview.txt"), any = listOf(day(4).lowercase(), "4 days", "2:30")))
        add(Case("my cholestrol", "messy", docs = setOf("blood_report.pdf"), any = listOf("182")))
        add(Case("pollution certificte expiry", "messy", docs = setOf("pollution_certificate.txt"), any = listOf(day(70).lowercase(), "70 days")))
        add(Case("whn is aaravs party", "messy", docs = setOf("aarav_party.txt"), any = listOf(day(50).lowercase(), "50 days")))
        add(Case("HOW MUCH IS THE RENT", "messy", docs = setOf("rent_agreement.txt"), any = listOf("28,000")))
        add(Case("Goa PNR", "messy", docs = setOf("goa_flight.pdf"), any = listOf("k9l2pq")))
        add(Case("6E-2194", "messy", docs = setOf("goa_flight.pdf"), any = listOf("07:15", "goa", "k9l2pq", "14a")))
        add(Case("maid salry", "messy", docs = setOf("maid.txt"), any = listOf("6,000")))
        add(Case("credit card min due", "messy", docs = setOf("credit_card.txt"), any = listOf("1,921")))
        add(Case("spanish", "messy", docs = setOf("spanish_class.txt"), any = listOf("lucia", "tuesday", "9,000", "7 pm")))
        add(Case("insurence premium", "messy", docs = setOf("health_policy.pdf"), any = listOf(day(55).lowercase(), "55 days", "10,00,000")))
        add(Case("whats my netpay", "messy", docs = setOf("salary_slip.pdf"), any = listOf("84,150")))
        add(Case("parkng slot", "messy", docs = setOf("mall_parking.png"), any = listOf("118", "p2")))
        add(Case("dad gift", "messy", docs = setOf("dad_gift_ideas.txt"), any = listOf("wallet", "pen")))

        // ---- near-misses: something related is saved, the fact asked for is not ----
        miss("what is the interest rate on my home loan")
        miss("how much of my home loan is still outstanding")
        miss("what is my gym locker number")
        miss("who is my health insurance agent")
        miss("what was last month's gas bill")
        miss("who is Aarav's class teacher")
        miss("when did I buy my bike")
        miss("what is my blood sugar level")
        miss("which pharmacy did I buy the medicines from")
        miss("what is the fare of my train ticket")
        miss("what is the name of the Ola driver")
        miss("who designed the logo")
        miss("what is the router admin password")
        miss("what was my previous address")
        miss("who is mom's doctor")
        miss("what is mom's blood group")
        miss("how many calories are in the dal")
        miss("who wrote Deep Work")
        miss("who is the sponsor of Project Orion")
        miss("what salary did Zeta Labs offer me")
        miss("when did I buy my laptop")
        miss("what is the return on my mutual fund")
        miss("when does my rent go up")
        miss("what is the baggage allowance on my Goa flight")
        miss("what did the concert ticket cost")
        miss("what is my dentist's phone number")
        miss("which RTO issued my driving licence")
        miss("what is my maid's phone number")
        miss("how much was the parking fee")
        miss("what is my bonus")
        miss("what is my credit card limit")
        miss("how much was the Singapore visa fee")
        miss("how old is Mimi the cat")
        miss("what is the budget for Aarav's party")
        miss("who owns the car with the pollution certificate")
        miss("what is the secretary's phone number at my society")
        miss("when does my Spanish course start")
        miss("where is the passport office")
        miss("what is my bike insurance claim number")
        miss("when is the exam for my lecture course")
        miss("what is dad's shoe size")

        // ---- things that are not saved at all ----
        for (question in listOf(
            "what is my Netflix password", "when is my sister's wedding", "what is my Aadhaar number",
            "who is my boss", "where did I park my scooter", "what is my PAN number",
            "when is my daughter's school exam", "what is my blood pressure", "which hotel am I staying at in Dubai",
            "what is my car registration number", "who is my family doctor", "when is my next vacation",
            "what is my electricity bill amount", "how much is my home insurance", "what is the name of my first school",
            "when is my uncle's birthday", "what is my Amazon order number", "what is my bank account number",
            "which movie did I watch last week", "what is my wife's phone number",
        )) miss(question, "farmiss")

        // ---- days ----
        add(Case("what did I save yesterday", "date", docs = setOf("cab_receipt.png"), any = listOf("cab", "ola")))
        add(Case("what did I save today", "date", docs = setOf("mall_parking.png"), any = listOf("parking")))
        add(Case("what did I upload 2 days ago", "date", docs = setOf("upi_receipt.png"), any = listOf("upi", "fresh basket")))
        add(Case("what did I save 4 days ago", "date", emptyDay = true))
        add(Case("anything saved yesterday", "date", docs = setOf("cab_receipt.png"), any = listOf("cab", "ola")))
        add(Case("what did I add today", "date", docs = setOf("mall_parking.png"), any = listOf("parking")))

        // ---- reasoning over dates ----
        add(Case("is my gas bill overdue", "reasoning", docs = setOf("gas_bill.txt"), any = listOf("not overdue", day(5).lowercase(), "5 days", "in 5"), none = listOf("is overdue", "was due")))
        add(Case("how many days until my train", "reasoning", docs = setOf("train_ticket.pdf"), any = listOf("25")))
        add(Case("how many days until my interview", "reasoning", docs = setOf("job_interview.txt"), any = listOf("4")))
        add(Case("how many days until the credit card payment is due", "reasoning", docs = setOf("credit_card.txt"), any = listOf("8")))
        add(Case("did I already pay the school fee", "reasoning", docs = setOf("school_receipt.png"), any = listOf("paid", "32,000", "yes")))
        add(Case("is my pollution certificate still valid", "reasoning", docs = setOf("pollution_certificate.txt"), any = listOf("valid", "yes", day(70).lowercase(), "70 days")))
        add(Case("how long until the society maintenance is due", "reasoning", docs = setOf("society_maintenance.txt"), any = listOf("18")))
        add(Case("when did I submit my visa application", "reasoning", docs = setOf("singapore_visa.txt"), any = listOf(day(-6).lowercase(), "6 days")))

        // ---- yes / no ----
        add(Case("do I have a gym membership", "yesno", docs = setOf("gym.txt"), any = listOf("gym", "14,999", "yes")))
        add(Case("do I have a health insurance policy", "yesno", docs = setOf("health_policy.pdf"), any = listOf("star health", "sh-660021", "yes", "policy")))
        add(Case("do I own a cat", "yesno", docs = setOf("cat_mimi.txt"), any = listOf("mimi", "cat", "yes")))
        add(Case("do I have a car loan", "yesno", notFound = true))
        add(Case("do I have a pet fish", "yesno", notFound = true))
        add(Case("did I save a recipe", "yesno", docs = setOf("dal_recipe.txt"), any = listOf("dal", "yes", "recipe")))
    }
}
