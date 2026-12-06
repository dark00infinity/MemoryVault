# Fusion diagnostic: the 22 past-cut questions (EmbeddingGemma 2, chunker V1, S24, 4 Nov 2026)

Rank of the chunk that holds the answer in each search channel (1 = best; – = not in that list), its rank after fusion, and whether it reached the prompt. Fusion unchanged; prompt limits: 5 chunks, 4,000 characters, 2 chunks per item.

| Question | dense | corrected dense | keyword | expansion kw | expansion dense | date saved | date content | fused | in prompt? | what took its place |
|---|---|---|---|---|---|---|---|---|---|---|
| What was the reference number of my HDFC credit card payment in August 2026? | 1 | – | 1 | – | – | – | – | 1 | yes |  |
| What was the closing balance on my August 2026 Northfield Bank statement? | 1 | – | 1 | – | – | – | – | 1 | yes |  |
| What were the total withdrawals on my August 2026 Northfield Bank statement? | 1 | – | 1 | – | – | – | – | 1 | yes |  |
| How much did I pay for my Tata Play DTH recharge in August 2026? | 9 | – | 1 | – | – | – | – | 1 | yes |  |
| How much did I pay Sunrise Power from my bank account in August 2026? | 5 | – | 2 | – | – | – | – | 1 | yes |  |
| How much was my Axis mutual fund SIP debit in August 2026? | 2 | – | 1 | – | – | – | – | 1 | yes |  |
| How much was the LIC premium debited from my Northfield Bank account in August 2026? | 10 | – | 11 | – | – | – | – | 7 | no: size budget, look-alike item in prompt | bank_statement_2026_08#0; bank_statement_2026_07#0 |
| How much did I spend at Croma Electronics in August 2026? | 1 | – | 1 | – | – | – | – | 1 | yes |  |
| What is the generation reference printed at the bottom of my August 2026 Northfield Bank statement? | 1 | – | 2 | – | – | – | – | 1 | yes |  |
| What was the closing balance on my July 2026 Northfield Bank statement? | 1 | – | 2 | – | – | – | – | 1 | yes |  |
| What was the reference number of my HDFC credit card payment in July 2026? | 1 | – | 2 | – | – | – | – | 1 | yes |  |
| How much did I pay Sunrise Power from my bank account in July 2026? | 5 | – | 3 | – | – | – | – | 1 | yes |  |
| How much was the LIC premium debited from my Northfield Bank account in July 2026? | 4 | – | 11 | – | – | – | – | 5 | no: size budget, look-alike item in prompt | bank_statement_2026_08#0; bank_statement_2026_07#0 |
| How much was my Axis mutual fund SIP debit in July 2026? | 2 | – | 1 | – | – | – | – | 1 | yes |  |
| How much was the LIC premium debited from my Riverbend Cooperative Bank account in August 2026? | 6 | – | – | – | – | – | – | 8 | no: per-file cap of 2 | bank_statement_scan_2026_08#0; bank_statement_scan_2026_08#2; insurance_schedule_2026#0 |
| How much did I pay Mahanagar Gas in August 2026 according to my Riverbend statement? | 1 | – | 1 | – | – | – | – | 1 | yes |  |
| How much municipal tax did I pay in August 2026 according to my Riverbend statement? | 10 | – | 1 | – | – | – | – | 5 | no: per-file cap of 2 | bank_statement_scan_2026_08#0; bank_statement_scan_2026_08#2; bijli_notice_hi#0 |
| How long was my call to 022 6781 4402 in the September 2026 mobile bill? | 2 | – | 1 | – | – | – | – | 2 | no: size budget | mobile_bill_2026_09#0; electricity_bill_2026_09#1; electricity_bill_2026_08#1 |
| What was the charge for my call to +971 4 555 0192 in the September 2026 mobile bill? | 1 | – | 1 | – | – | – | – | 1 | yes |  |
| What is the package rate for lithotripsy in my 2026 HealthFirst policy? | 1 | – | – | – | – | – | – | 4 | no: per-file cap of 2 | insurance_schedule_2026#4; insurance_schedule_2026#0 |
| What is the package rate for a haemodialysis session in my 2026 HealthFirst policy? | 1 | – | 3 | – | – | – | – | 2 | no: size budget | insurance_schedule_2026#4; insurance_schedule_2026#0 |
| What was the package rate for lithotripsy in my 2025 HealthFirst policy? | 2 | – | – | – | – | – | – | 9 | no: per-file cap of 2, look-alike item in prompt | insurance_schedule_2025#4; insurance_schedule_2025#6; insurance_schedule_2026#6 |
