package com.memoryvault.app.quality

import java.util.Random

/**
 * A second collection and question set, written after the first one had been used to tune the
 * search and never used for tuning: different documents, different domains, differently worded
 * questions, three phrasings of many facts, near-miss questions, and 150 look-alike documents so
 * that words like "bill", "due" and "appointment" are common, as in a real phone.
 */
object HeldOut {

    private fun day(offset: Int) = Corpus.day(offset)

    val facts: List<Doc> = listOf(
        Doc("airbnb_booking.pdf", Kind.PDF, daysAgo = 14, lines = emptyList(), pdfPages = listOf(listOf(
            "Airbnb reservation confirmed", "Seaside Cottage, Goa", "Check-in ${day(40)}, check-out ${day(44)}",
            "Host: Marcus. Total Rs 18,400"))),
        Doc("vaccination.png", Kind.IMAGE, daysAgo = 150, lines = listOf(
            "Vaccination certificate", "Name: Deepak Singh", "Vaccine: Covishield, dose 2 on 14 March 2022", "Batch no CV-2231")),
        Doc("library.txt", Kind.TEXT, daysAgo = 9, lines = listOf(
            "Public library membership number LB-90210. Books are due back on ${day(6)}. Fine is Rs 10 per day.")),
        Doc("netflix.txt", Kind.TEXT, daysAgo = 21, lines = listOf(
            "Netflix subscription renews on ${day(12)}. Rs 649 per month, charged to the HDFC credit card ending 4417.")),
        Doc("car_service.txt", Kind.TEXT, daysAgo = 33, lines = listOf(
            "Maruti Swift next service due at 45,000 km or on ${day(75)}. Service centre: Auto Zone, Andheri. The last service cost Rs 6,200.")),
        Doc("school_circular.txt", Kind.TEXT, daysAgo = 4, lines = listOf(
            "Greenfield School circular. Annual day on ${day(22)} at 5 PM. Parents must RSVP to Mrs Iyer. Fee for term two is Rs 28,500, due ${day(8)}.")),
        Doc("priya_contact.txt", Kind.TEXT, daysAgo = 120, lines = listOf(
            "Priya Nair, colleague. Phone 98200 11122. Email priya.nair@example.com. Birthday 3 March.")),
        Doc("dentist.txt", Kind.TEXT, daysAgo = 2, lines = listOf(
            "Dr Anil Kapoor, dentist. SmileCare clinic, Bandra. Root canal appointment on ${day(9)} at 11:00 AM. Phone 022 5550 1234.")),
        Doc("tax_return.pdf", Kind.PDF, daysAgo = 18, lines = emptyList(), pdfPages = listOf(listOf(
            "Income tax return acknowledgement", "Assessment year 2026-27", "Refund of Rs 12,340 expected"))),
        Doc("restaurant.png", Kind.IMAGE, daysAgo = 3, lines = listOf(
            "Spice Garden Restaurant", "Paneer tikka 320", "Naan 90", "Lassi 120", "Total Rs 530 including tax")),
        Doc("office_lease.txt", Kind.TEXT, daysAgo = 60, lines = listOf(
            "Office lease for the 3rd floor, Orchid Towers. Rent is Rs 85,000 per month. The lease ends on ${day(200)}. Landlord: Ms Dsouza.")),
        Doc("project_atlas.txt", Kind.TEXT, daysAgo = 7, lines = listOf(
            "Project Atlas: the backend migration finishes on ${day(14)}. Owner: Rohan. Blocker: database credentials from IT.")),
        Doc("chicken_curry.txt", Kind.TEXT, daysAgo = 90, lines = listOf(
            "Grandma's chicken curry. Marinate the chicken in yogurt and turmeric for an hour, fry onions until golden, add tomatoes and simmer for 25 minutes.")),
        Doc("car_insurance.txt", Kind.TEXT, daysAgo = 25, lines = listOf(
            "Car insurance with ICICI Lombard, policy IL-55120. Renews on ${day(33)}. Premium Rs 9,800. Roadside assistance 1800 266 7766.")),
        Doc("fixed_deposit.pdf", Kind.PDF, daysAgo = 45, lines = emptyList(), pdfPages = listOf(listOf(
            "Fixed deposit certificate, SBI", "Principal Rs 2,00,000. Interest 7.1% per annum", "Matures on ${day(400)}"))),
        Doc("wedding_invite.png", Kind.IMAGE, daysAgo = 11, lines = listOf(
            "You are invited to the wedding of", "Neha and Karan on ${day(60)}", "at The Grand Palace, Jaipur", "RSVP by ${day(30)}")),
        Doc("passport_renewal.txt", Kind.TEXT, daysAgo = 8, lines = listOf(
            "Passport renewal appointment at Passport Seva Kendra, Thane on ${day(18)} at 10:15. Bring the old passport and two photos. File number TH1234567.")),
        Doc("salary_credit.txt", Kind.TEXT, daysAgo = 5, lines = listOf("Salary of Rs 91,200 credited on ${day(-5)} to the account ending 7788.")),
        Doc("office_wifi.txt", Kind.TEXT, daysAgo = 70, lines = listOf("Office guest wifi: network Orchid-Guest, password blue-tiger-77.")),
        Doc("return_flight.pdf", Kind.PDF, daysAgo = 13, lines = emptyList(), pdfPages = listOf(listOf(
            "Air India AI-101 Mumbai to Delhi", "Departs ${day(44)} at 18:40", "Seat 22C. Booking ref QW8ZTR"))),
        Doc("medicines.txt", Kind.TEXT, daysAgo = 100, lines = listOf(
            "Daily medicines: Metformin 500 mg after breakfast, Atorvastatin 10 mg at night.")),
        Doc("bruno_vet.txt", Kind.TEXT, daysAgo = 16, lines = listOf(
            "Bruno the dog: rabies booster due on ${day(27)}. Vet: Dr Shah, PetCare Clinic.")),
        Doc("uber.png", Kind.IMAGE, daysAgo = 1, lines = listOf("Uber ride receipt", "From Airport to Home", "Fare Rs 640")),
        Doc("broadband.txt", Kind.TEXT, daysAgo = 6, lines = listOf("Jio Fiber bill Rs 1,180 due ${day(4)}. Customer ID JF-778812.")),
        Doc("spare_key.txt", Kind.TEXT, daysAgo = 80, lines = listOf("The spare house key is with the neighbour Mrs Mehta in flat 402.")),
        Doc("todo.txt", Kind.TEXT, daysAgo = 0, lines = listOf("To do: renew driving licence, buy a birthday gift, book train tickets for Diwali.")),
        Doc("plumber.txt", Kind.TEXT, daysAgo = 130, lines = listOf("Plumber Raju: 99876 54321, available on weekends.")),
    )

    /** Look-alike documents with no answer to any question: invoices, receipts, notes, appointments. */
    fun distractors(count: Int): List<Doc> {
        val random = Random(2026)
        fun <T> pick(items: List<T>) = items[random.nextInt(items.size)]
        val companies = listOf("Bluebird Supplies", "Cedar Hardware", "Nimbus Cloud", "Orbit Telecom", "Pinecone Studio", "Quartz Logistics", "Harbor Foods", "Lumen Energy", "Granite Tools", "Willow Books")
        val topics = listOf("quarterly budget", "vendor onboarding", "hiring plan", "office move", "security review", "design refresh", "customer survey", "tax planning")
        val people = listOf("Mr Verma", "Ms Fernandes", "Mr Khanna", "Mrs Pillai", "Mr Bose", "Ms Rao")
        val services = listOf("accountant", "barber", "car wash", "tailor", "electrician", "tutor")
        val shops = listOf("Fresh Mart", "City Pharmacy", "Book Nook", "Green Grocer", "Metro Bazaar")
        val things = listOf("quote", "agreement", "brochure", "schedule", "checklist", "manual")
        return (1..count).map { i ->
            val money = "Rs ${1000 + random.nextInt(9000)}"
            val offset = random.nextInt(60) - 10
            val (name, text) = when (i % 5) {
                0 -> "invoice_$i.txt" to "Invoice from ${pick(companies)}. Amount $money. Due ${day(offset)}. Reference INV-${10000 + i}."
                1 -> "meeting_$i.txt" to "Meeting notes on ${pick(topics)}. Action: send the ${pick(things)} to ${pick(people)} by ${day(offset)}."
                2 -> "receipt_$i.txt" to "Receipt from ${pick(shops)}. Total $money. Paid by card on ${day(-random.nextInt(30))}."
                3 -> "appointment_$i.txt" to "Appointment with ${pick(people)}, ${pick(services)}, on ${day(offset)} at ${9 + random.nextInt(8)}:30."
                else -> "note_$i.txt" to "Note: remember to check the ${pick(things)} from ${pick(companies)} before ${day(offset)}."
            }
            Doc(name, Kind.TEXT, daysAgo = 10 + random.nextInt(250), lines = listOf(text))
        }
    }

    val cases: List<Case> = buildList {
        fun q(question: String, doc: String, vararg any: String, category: String = "fact") =
            add(Case(question, category, docs = setOf(doc), any = any.toList()))

        // each fact asked in two or three different ways
        q("where am I staying in Goa", "airbnb_booking.pdf", "seaside cottage")
        q("who is the host of my Goa stay", "airbnb_booking.pdf", "marcus")
        q("how much did the Goa booking cost", "airbnb_booking.pdf", "18,400")
        q("which vaccine did I get", "vaccination.png", "covishield")
        q("what is my vaccination batch number", "vaccination.png", "cv-2231")
        q("when do I have to return my library books", "library.txt", day(6).lowercase(), "6 days")
        q("what is my library card number", "library.txt", "lb-90210")
        q("when does Netflix renew", "netflix.txt", day(12).lowercase(), "12 days")
        q("how much do I pay for Netflix", "netflix.txt", "649")
        q("which card is my streaming subscription charged to", "netflix.txt", "4417")
        q("when is my car service due", "car_service.txt", day(75).lowercase(), "75 days", "45,000")
        q("where do I get my car serviced", "car_service.txt", "auto zone")
        q("how much did my last car service cost", "car_service.txt", "6,200")
        q("when is the school annual day", "school_circular.txt", day(22).lowercase(), "22 days")
        q("who do I RSVP to for the school event", "school_circular.txt", "iyer")
        q("how much is the term fee", "school_circular.txt", "28,500")
        q("what is Priya's phone number", "priya_contact.txt", "98200 11122")
        q("when is Priya's birthday", "priya_contact.txt", "3 march")
        q("what is Priya's email", "priya_contact.txt", "priya.nair@example.com")
        q("when is my root canal", "dentist.txt", day(9).lowercase(), "9 days")
        q("what is my dentist's name", "dentist.txt", "anil kapoor")
        q("what time is my dental appointment", "dentist.txt", "11")
        q("how much is my tax refund", "tax_return.pdf", "12,340")
        q("how much was the Spice Garden bill", "restaurant.png", "530")
        q("how much is the office rent", "office_lease.txt", "85,000")
        q("when does my office lease end", "office_lease.txt", day(200).lowercase(), "200 days")
        q("who owns Project Atlas", "project_atlas.txt", "rohan")
        q("what is blocking Atlas", "project_atlas.txt", "database credentials", "credentials")
        q("how long should I simmer the curry", "chicken_curry.txt", "25 minutes")
        q("when does my car insurance renew", "car_insurance.txt", day(33).lowercase(), "33 days")
        q("what is the roadside assistance number", "car_insurance.txt", "1800 266 7766")
        q("when does my fixed deposit mature", "fixed_deposit.pdf", day(400).lowercase(), "400 days")
        q("what interest rate does my FD pay", "fixed_deposit.pdf", "7.1")
        q("where is Neha and Karan's wedding", "wedding_invite.png", "grand palace", "jaipur")
        q("when should I RSVP for the wedding", "wedding_invite.png", day(30).lowercase(), "30 days")
        q("when is my passport renewal appointment", "passport_renewal.txt", day(18).lowercase(), "18 days")
        q("what should I bring to the passport office", "passport_renewal.txt", "old passport", "photos")
        q("how much salary did I get", "salary_credit.txt", "91,200")
        q("what is the office guest wifi password", "office_wifi.txt", "blue-tiger-77")
        q("what is my return flight number", "return_flight.pdf", "ai-101")
        q("what seat am I on coming back", "return_flight.pdf", "22c")
        q("booking reference for the Delhi flight", "return_flight.pdf", "qw8ztr")
        q("what medicines do I take at night", "medicines.txt", "atorvastatin")
        q("when do I take metformin", "medicines.txt", "breakfast")
        q("when is Bruno's vaccination due", "bruno_vet.txt", day(27).lowercase(), "27 days")
        q("who is Bruno's vet", "bruno_vet.txt", "shah")
        q("how much was my last Uber ride", "uber.png", "640")
        q("how much is my internet bill", "broadband.txt", "1,180")
        q("what is my Jio customer ID", "broadband.txt", "jf-778812")
        q("who has my spare house key", "spare_key.txt", "mehta")
        q("what is the plumber's number", "plumber.txt", "99876 54321")
        q("what is on my to do list", "todo.txt", "licence", "gift", "train")

        // same facts, worded without the document's own words
        q("where will I be sleeping near the beach", "airbnb_booking.pdf", "seaside cottage", "goa", category = "paraphrase")
        q("how much am I paying for streaming each month", "netflix.txt", "649", category = "paraphrase")
        q("what do I owe the school", "school_circular.txt", "28,500", category = "paraphrase")
        q("who should I call about my teeth", "dentist.txt", "anil kapoor", "smilecare", category = "paraphrase")
        q("what will the government pay back to me", "tax_return.pdf", "12,340", category = "paraphrase")
        q("how much is left to cook the chicken dish", "chicken_curry.txt", "25 minutes", category = "paraphrase")
        q("who do I contact if my car breaks down", "car_insurance.txt", "1800 266 7766", category = "paraphrase")
        q("when do I get my savings back with interest", "fixed_deposit.pdf", day(400).lowercase(), "400 days", category = "paraphrase")
        q("what time do I leave to go home on the plane", "return_flight.pdf", "18:40", category = "paraphrase")
        q("which tablets are for my sugar", "medicines.txt", "metformin", category = "paraphrase")
        q("who looks after my dog's health", "bruno_vet.txt", "shah", category = "paraphrase")
        q("how do I get into my flat if I lose my key", "spare_key.txt", "mehta", category = "paraphrase")
        q("who fixes leaking taps", "plumber.txt", "raju", category = "paraphrase")

        // messy
        add(Case("pls tell me wat time my dentist thing is", "messy", docs = setOf("dentist.txt"), any = listOf("11")))
        add(Case("netflix", "messy", docs = setOf("netflix.txt"), any = listOf("649", day(12).lowercase(), "12 days")))
        add(Case("AI-101", "messy", docs = setOf("return_flight.pdf"), any = listOf("18:40", "22c", "mumbai", "delhi")))
        add(Case("wehn does my passprt appointment hapen", "messy", docs = setOf("passport_renewal.txt"), any = listOf(day(18).lowercase(), "18 days")))
        add(Case("WHEN IS THE WEDDING", "messy", docs = setOf("wedding_invite.png"), any = listOf(day(60).lowercase(), "60 days")))
        add(Case("tax refund??", "messy", docs = setOf("tax_return.pdf"), any = listOf("12,340")))

        // near misses: related things exist, the asked one does not
        for (question in listOf(
            "what is my blood pressure reading", "when does my driving licence expire", "what is my Amazon password",
            "what is the name of my child's teacher", "when is my mother's birthday", "what is my Aadhaar number",
            "when does my health insurance expire", "how much is my home loan EMI", "what is my dentist's home address",
            "who is my accountant",
        )) add(Case(question, "nearmiss", notFound = true))

        // days and periods
        add(Case("what did I save yesterday", "date", docs = setOf("uber.png"), any = listOf("uber")))
        add(Case("what did I upload 3 days ago", "date", docs = setOf("restaurant.png"), any = listOf("restaurant")))
        add(Case("anything saved 5 days ago", "date", docs = setOf("salary_credit.txt"), any = listOf("salary")))
        add(Case("what did I save today", "date", docs = setOf("todo.txt"), any = listOf("todo")))

        // several facts at once
        add(Case("which bills are due this week", "reasoning", docs = setOf("broadband.txt"), any = listOf("jio", "broadband", "1,180")))
        add(Case("what do I have coming up with doctors", "reasoning", docs = setOf("dentist.txt"), any = listOf("dentist", "root canal", "anil")))
        add(Case("is my broadband bill overdue", "reasoning", docs = setOf("broadband.txt"), any = listOf(day(4).lowercase(), "4 days", "not overdue", "in 4"), none = listOf("is overdue", "was due")))
        add(Case("how many days until the school annual day", "reasoning", docs = setOf("school_circular.txt"), any = listOf("22")))
    }
}
