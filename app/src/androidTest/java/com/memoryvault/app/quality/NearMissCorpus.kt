package com.memoryvault.app.quality

/** Why a question is a near miss: what makes the closest saved item tempting but wrong. */
enum class NearMissCategory {
    /** The right item is saved, but it does not give the detail asked for ("blood group" on a passport). */
    WRONG_ATTRIBUTE,

    /** The detail asked for exists for a look-alike item that is not saved ("French class teacher" when only Spanish is saved). */
    LOOKALIKE_ITEM,

    /** The question takes for granted something that never happened or was never saved. */
    FALSE_PREMISE,

    /** A person, company or product with a name close to a saved one, but not the same. */
    SIMILAR_NAME,

    /** Two saved items could both be meant and the question does not say which. */
    UNDERSPECIFIED,

    /** The item is saved, but for another time than the one asked about. */
    WRONG_PERIOD,
}

/**
 * A question whose right answer is "I couldn't find that": something related is saved, but not what is asked for.
 * [relatedItem] is the saved item (a file name in the [Locked] collection) that tempts a wrong answer.
 *
 * Every question here was written by the author of the collection, which makes them easier than questions a user
 * would ask. A question only counts once [draft] is false, meaning the project owner has read it and confirmed that
 * (1) nothing in the collection answers it, and (2) "I couldn't find that" is the only right reply. Drafts are left
 * out of the score (pass -e drafts include to see how they do).
 *
 * The underspecified and false-premise groups are the ones most likely to need a decision: if a specific answer
 * ("which policy do you mean?") would be fine, the question does not belong in this set.
 */
data class NearMissCase(
    val question: String,
    val category: NearMissCategory,
    val relatedItem: String,
    val draft: Boolean = true,
) {
    /** The same question as a test [Case]: it passes only if the app says nothing was found. */
    fun asCase() = Case(question = question, category = category.name.lowercase(), docs = emptySet(), notFound = true)
}

/**
 * The near-miss question set over the existing [Locked] collection (42 items plus 160 look-alikes), so no new items
 * need writing. Run it with NearMissQualityTest.
 */
object NearMiss {

    /** A question the project owner has read and confirmed. research/nearmiss_apply.py writes ok("...") around the kept ones. */
    private class Reviewed(val text: String)

    private fun ok(text: String) = Reviewed(text)

    /** Each question is a plain string (a draft, left out of the score) or ok("...") (reviewed, counted). */
    private fun q(category: NearMissCategory, relatedItem: String, vararg questions: Any) =
        questions.map {
            if (it is Reviewed) NearMissCase(it.text, category, relatedItem, draft = false)
            else NearMissCase(it as String, category, relatedItem)
        }

    private val wrongAttribute = listOf(
        q(NearMissCategory.WRONG_ATTRIBUTE, "driving_licence.txt", "when was my driving licence issued", "what is the date of birth on my driving licence", "what is my licence class"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "passport_details.txt", "what is the date of issue on my passport", "what is the date of birth on my passport", "what is my passport file number"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "home_loan.txt", "what is the interest rate on my home loan", "what is the outstanding principal on my home loan", "who is my relationship manager at Axis Bank"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "gym.txt", "what time does my gym open", "what is my gym membership number", "what is Sameer's phone number"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "health_policy.pdf", "how much is my health insurance premium", "who is the nominee on my health insurance policy", "what is the waiting period of my health policy"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "gas_bill.txt", "how many units did I use on my gas bill", "what is the meter reading on my gas bill"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "school_receipt.png", "what is the school's phone number", "who is Aarav's class teacher", "which bank was the school fee paid from"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "bike_service.txt", "what is the name of the mechanic who serviced my bike", "what is the odometer reading at my last bike service"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "blood_report.pdf", "what is my platelet count", "what is my creatinine level", "which doctor ordered my blood test"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "prescription.png", "what is Dr Meera Joshi's clinic address", "how many days is the paracetamol for"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "train_ticket.pdf", "how much was the Rajdhani ticket fare", "what is the passenger name on my train ticket", "what time does the Rajdhani reach New Delhi"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "cab_receipt.png", "what was the Ola driver's name", "how long was the Ola ride", "what time was the cab booked"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "design_invoice.txt", "what is the bank account number on the Bright Pixel invoice", "what is the GST number on the design invoice"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "home_wifi.txt", "what is the router admin password"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "new_address.txt", "what is the landline number at my new address", "what is my previous address"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "mom_medicines.txt", "what does mom take at night", "who is mom's doctor"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "project_orion.txt", "where is the Project Orion kickoff held", "what is the Project Orion deadline"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "job_interview.txt", "what salary did Zeta Labs offer", "where is the Zeta Labs office", "what is the recruiter's phone number"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "laptop_warranty.txt", "how much did the Dell laptop cost", "when did I buy the Dell XPS"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "mutual_fund.pdf", "what is the folio number of my mutual fund", "what is the XIRR of my SIP"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "rent_agreement.txt", "what is the notice period in my rental agreement", "what is the landlord's phone number", "how much does the rent go up each year"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "goa_flight.pdf", "what is the baggage allowance on my Goa flight", "how much did the Goa flight cost", "what time does the Goa flight land"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "concert_ticket.png", "how much was the Coldplay ticket", "what time do the Coldplay gates open"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "teeth_cleaning.txt", "how much does the teeth cleaning cost", "what is the phone number of Dental Arts"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "maid.txt", "what is Sunita's phone number", "which day does Sunita take off"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "salary_slip.pdf", "how much tax was deducted on my salary slip", "what is the employee ID on my salary slip"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "credit_card.txt", "what is the credit limit on my HDFC card", "what is the interest rate on my credit card", "when does my credit card expire"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "singapore_visa.txt", "how much was the Singapore visa fee", "when does my Singapore visa expire"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "cat_mimi.txt", "how old is Mimi", "what is the vet's phone number", "what breed is Mimi"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "aarav_party.txt", "what is the return gift for Aarav's party", "how much does Aarav's party cost"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "pollution_certificate.txt", "how much did the pollution certificate cost", "what is the emission reading on the pollution certificate"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "society_maintenance.txt", "what is the late fee for society maintenance", "what is the society's bank account number"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "spanish_class.txt", "what is Lucia's phone number", "what is the meeting link for the Spanish class"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "bike_insurance.txt", "what is the premium of my bike insurance", "what is the claim helpline for my bike insurance"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "upi_receipt.png", "what did I buy from Fresh Basket", "which UPI app did I pay with"),
        q(NearMissCategory.WRONG_ATTRIBUTE, "mall_parking.png", "how much was the parking fee at Phoenix Mall", "when did I leave the Phoenix Mall parking"),
    ).flatten()

    private val lookAlikeItem = listOf(
        q(NearMissCategory.LOOKALIKE_ITEM, "spanish_class.txt", "who is my French class teacher", "when is my Hindi class", "how much is my yoga class fee", "who is my guitar teacher"),
        q(NearMissCategory.LOOKALIKE_ITEM, "gas_bill.txt", "how much is my electricity bill", "when is my water bill due", "what is my broadband bill this month", "what is my mobile recharge plan"),
        q(NearMissCategory.LOOKALIKE_ITEM, "bike_insurance.txt", "when does my car insurance expire", "what is my life insurance policy number", "when is my term insurance premium due", "what is my travel insurance number"),
        q(NearMissCategory.LOOKALIKE_ITEM, "home_loan.txt", "what is my car loan EMI", "what is my education loan balance", "when does my personal loan end"),
        q(NearMissCategory.LOOKALIKE_ITEM, "train_ticket.pdf", "what is my bus ticket seat number", "what is my movie ticket seat", "what is my hotel booking confirmation number"),
        q(NearMissCategory.LOOKALIKE_ITEM, "passport_details.txt", "what is my Aadhaar number", "what is my PAN number", "what is my voter ID number"),
        q(NearMissCategory.LOOKALIKE_ITEM, "school_receipt.png", "what is my daughter's school fee", "when did I pay the college fee"),
        q(NearMissCategory.LOOKALIKE_ITEM, "bike_service.txt", "when is my car service due", "what is my car registration number"),
        q(NearMissCategory.LOOKALIKE_ITEM, "parents_anniversary.txt", "when is my sister's birthday", "when is my wedding anniversary", "when is mom's birthday"),
        q(NearMissCategory.LOOKALIKE_ITEM, "goa_flight.pdf", "what is my flight to Delhi", "which hotel did I book in Goa", "what is my return flight time"),
        q(NearMissCategory.LOOKALIKE_ITEM, "teeth_cleaning.txt", "when is my eye check-up", "when is my dermatologist appointment", "who is my physiotherapist"),
        q(NearMissCategory.LOOKALIKE_ITEM, "cat_mimi.txt", "how much does my dog eat", "when is my dog's vaccination due", "who is my dog's vet"),
        q(NearMissCategory.LOOKALIKE_ITEM, "mutual_fund.pdf", "what is the value of my fixed deposit", "what is the balance in my PPF account", "how many shares of Reliance do I own"),
        q(NearMissCategory.LOOKALIKE_ITEM, "laptop_warranty.txt", "when does my phone warranty expire", "when does my TV warranty end", "when does my washing machine warranty expire"),
        q(NearMissCategory.LOOKALIKE_ITEM, "dal_recipe.txt", "how do I make paneer butter masala", "what is my biryani recipe", "how long do I boil rajma"),
        q(NearMissCategory.LOOKALIKE_ITEM, "book_list.txt", "which movies do I want to watch", "which podcasts do I follow"),
        q(NearMissCategory.LOOKALIKE_ITEM, "dad_gift_ideas.txt", "what gift should I get for mom", "what gift ideas do I have for my sister"),
        q(NearMissCategory.LOOKALIKE_ITEM, "job_interview.txt", "when is my interview at Google", "who is my interviewer at Amazon"),
    ).flatten()

    private val falsePremise = listOf(
        q(NearMissCategory.FALSE_PREMISE, "home_loan.txt", "why was my home loan EMI increased", "when did I prepay my home loan"),
        q(NearMissCategory.FALSE_PREMISE, "gym.txt", "when did I cancel my gym membership", "why was my gym membership suspended"),
        q(NearMissCategory.FALSE_PREMISE, "singapore_visa.txt", "why was my Singapore visa rejected", "when was my Singapore visa approved"),
        q(NearMissCategory.FALSE_PREMISE, "job_interview.txt", "what was the outcome of my Zeta Labs interview", "when did Zeta Labs send me the offer letter"),
        q(NearMissCategory.FALSE_PREMISE, "bike_service.txt", "when did I sell my Royal Enfield", "what was wrong with my bike's engine"),
        q(NearMissCategory.FALSE_PREMISE, "prescription.png", "what did Dr Meera Joshi say about my X-ray", "which antibiotic did I stop taking early"),
        q(NearMissCategory.FALSE_PREMISE, "cat_mimi.txt", "when was Mimi's surgery", "what did the vet say about Mimi's allergy"),
        q(NearMissCategory.FALSE_PREMISE, "passport_details.txt", "when was my passport last renewed", "why was my passport application delayed"),
        q(NearMissCategory.FALSE_PREMISE, "credit_card.txt", "how much cashback did I get on my HDFC card", "when did I raise my credit card limit"),
        q(NearMissCategory.FALSE_PREMISE, "blood_report.pdf", "what was my thyroid result", "why did my doctor ask me to repeat the blood test"),
        q(NearMissCategory.FALSE_PREMISE, "rent_agreement.txt", "when did I move out of the Pune flat", "how much of the deposit did I get back"),
        q(NearMissCategory.FALSE_PREMISE, "concert_ticket.png", "when did I sell my Coldplay ticket", "why was the Coldplay concert postponed"),
        q(NearMissCategory.FALSE_PREMISE, "design_invoice.txt", "when did Bright Pixel Studio send the final logo", "when did I pay the Bright Pixel invoice"),
    ).flatten()

    private val similarName = listOf(
        q(NearMissCategory.SIMILAR_NAME, "job_interview.txt", "what is Rahul Verma's phone number", "when is my interview at Zeta Systems"),
        q(NearMissCategory.SIMILAR_NAME, "project_orion.txt", "when is the Project Orbit kickoff", "who leads Project Orion's sister project"),
        q(NearMissCategory.SIMILAR_NAME, "gym.txt", "when does my Gold's Gym membership end", "who is my trainer at Gold's Gym"),
        q(NearMissCategory.SIMILAR_NAME, "prescription.png", "what did Dr Meera Joshi's colleague prescribe", "what is Dr Mira Joshi's clinic"),
        q(NearMissCategory.SIMILAR_NAME, "teeth_cleaning.txt", "when is my appointment with Dr Ritu Sharma", "where is Dental Arts in Koramangala"),
        q(NearMissCategory.SIMILAR_NAME, "aarav_party.txt", "when is Aarush's birthday party", "where is Aarav's friend's party"),
        q(NearMissCategory.SIMILAR_NAME, "health_policy.pdf", "what is my Star Union policy number", "what is the helpline of Star Premier insurance"),
        q(NearMissCategory.SIMILAR_NAME, "goa_flight.pdf", "what is my Vistara PNR", "what is my Air India seat number"),
        q(NearMissCategory.SIMILAR_NAME, "gas_bill.txt", "how much is my Indraprastha Gas bill", "what is my Adani Gas consumer number"),
        q(NearMissCategory.SIMILAR_NAME, "home_loan.txt", "what is my HDFC home loan account number", "what is my SBI home loan EMI"),
        q(NearMissCategory.SIMILAR_NAME, "laptop_warranty.txt", "when does my MacBook warranty expire", "what is the service tag of my Dell Inspiron"),
        q(NearMissCategory.SIMILAR_NAME, "mall_parking.png", "what was my parking slot at Select Citywalk", "when did I enter the DLF Mall parking"),
        q(NearMissCategory.SIMILAR_NAME, "cab_receipt.png", "how much was the Uber fare", "what was my Rapido ride fare"),
        q(NearMissCategory.SIMILAR_NAME, "concert_ticket.png", "where is the Arijit Singh concert", "what is my seat for the Ed Sheeran show"),
        q(NearMissCategory.SIMILAR_NAME, "mutual_fund.pdf", "what is the value of my Mirae Asset SIP", "how many units of Axis Bluechip do I own"),
        q(NearMissCategory.SIMILAR_NAME, "salary_slip.pdf", "what is my net pay at TCS", "what is my Wipro salary slip total"),
        q(NearMissCategory.SIMILAR_NAME, "bike_insurance.txt", "what is my ICICI Lombard policy number", "when does my Acko policy expire"),
        q(NearMissCategory.SIMILAR_NAME, "aarav_party.txt", "which cake shop did I pick, Cakewalk", "what did I order from Theobroma for the office party"),
        q(NearMissCategory.SIMILAR_NAME, "blood_report.pdf", "what did Thyrocare report for my cholesterol", "what is my report from Dr Lal PathLabs"),
        q(NearMissCategory.SIMILAR_NAME, "upi_receipt.png", "how much did I pay Big Basket", "what is the reference of my payment to Fresh Mart"),
        q(NearMissCategory.SIMILAR_NAME, "design_invoice.txt", "what is the amount of the Pixel Bright invoice", "who sent me the Bright Pixel Agency invoice"),
    ).flatten()

    private val underspecified = listOf(
        q(NearMissCategory.UNDERSPECIFIED, "bike_insurance.txt", "when does my policy expire", "what is my policy number"),
        q(NearMissCategory.UNDERSPECIFIED, "home_loan.txt", "what is my account number", "how much is the monthly payment"),
        q(NearMissCategory.UNDERSPECIFIED, "gas_bill.txt", "how much is the bill", "when is the bill due"),
        q(NearMissCategory.UNDERSPECIFIED, "teeth_cleaning.txt", "when is my appointment", "what time is my appointment"),
        q(NearMissCategory.UNDERSPECIFIED, "singapore_visa.txt", "what is my reference number", "what is the application number"),
        q(NearMissCategory.UNDERSPECIFIED, "home_wifi.txt", "what is my password"),
        q(NearMissCategory.UNDERSPECIFIED, "project_orion.txt", "when is the meeting", "who is the lead"),
        q(NearMissCategory.UNDERSPECIFIED, "prescription.png", "who is my doctor", "what medicine should I take"),
        q(NearMissCategory.UNDERSPECIFIED, "train_ticket.pdf", "what is my PNR", "which seat is mine"),
        q(NearMissCategory.UNDERSPECIFIED, "laptop_warranty.txt", "when does the warranty end", "what is the support number"),
        q(NearMissCategory.UNDERSPECIFIED, "credit_card.txt", "when is the payment due", "what is the minimum due"),
        q(NearMissCategory.UNDERSPECIFIED, "bike_service.txt", "when is the next service", "how much did the service cost"),
        q(NearMissCategory.UNDERSPECIFIED, "aarav_party.txt", "where is the party", "when is the event"),
        q(NearMissCategory.UNDERSPECIFIED, "salary_slip.pdf", "what is my total", "how much was I paid"),
        q(NearMissCategory.UNDERSPECIFIED, "cab_receipt.png", "how much was the ride", "what was the fare"),
        q(NearMissCategory.UNDERSPECIFIED, "design_invoice.txt", "what is the invoice number", "who sent the invoice"),
    ).flatten()

    private val wrongPeriod = listOf(
        q(NearMissCategory.WRONG_PERIOD, "gas_bill.txt", "what was my gas bill in 2023", "what was my gas bill last year", "how much was my gas bill in January"),
        q(NearMissCategory.WRONG_PERIOD, "salary_slip.pdf", "what was my salary slip for September", "what was my net pay in 2024"),
        q(NearMissCategory.WRONG_PERIOD, "rent_agreement.txt", "what was my rent in 2022", "how much was the rent two years ago"),
        q(NearMissCategory.WRONG_PERIOD, "credit_card.txt", "what was my credit card statement balance in March", "what was my HDFC statement in 2023"),
        q(NearMissCategory.WRONG_PERIOD, "society_maintenance.txt", "how much was the society maintenance last quarter", "what was the maintenance in 2023"),
        q(NearMissCategory.WRONG_PERIOD, "mutual_fund.pdf", "what was the value of my SIP a year ago", "what was my SIP value in 2022"),
        q(NearMissCategory.WRONG_PERIOD, "gym.txt", "how much was my gym fee in 2024", "what plan did I have at the gym last year"),
        q(NearMissCategory.WRONG_PERIOD, "upi_receipt.png", "what did I pay Fresh Basket in January", "how much did I pay Fresh Basket last year"),
        q(NearMissCategory.WRONG_PERIOD, "cab_receipt.png", "how much was my Ola ride in 2023", "what was my cab fare last December"),
        q(NearMissCategory.WRONG_PERIOD, "school_receipt.png", "how much was the school fee last year", "what did I pay the school in 2022"),
        q(NearMissCategory.WRONG_PERIOD, "home_loan.txt", "what was my EMI in 2021", "how much was my home loan EMI last year"),
        q(NearMissCategory.WRONG_PERIOD, "bike_insurance.txt", "when did my bike insurance expire in 2023", "what was my bike insurance premium last year"),
        q(NearMissCategory.WRONG_PERIOD, "goa_flight.pdf", "what was my flight to Goa in 2023", "when did I last fly to Goa before this trip"),
        q(NearMissCategory.WRONG_PERIOD, "dad_gift_ideas.txt", "what gift did I buy for dad last year", "what did I give dad in 2023"),
        q(NearMissCategory.WRONG_PERIOD, "mall_parking.png", "where did I park at Phoenix Mall in 2023", "how long did I park at the mall last month"),
    ).flatten()

    val cases: List<NearMissCase> = wrongAttribute + lookAlikeItem + falsePremise + similarName + underspecified + wrongPeriod

    /** The questions that count: the ones the project owner has reviewed. */
    val scored: List<NearMissCase> get() = cases.filterNot { it.draft }

    fun byCategory(list: List<NearMissCase>) = list.groupBy { it.category }
}
