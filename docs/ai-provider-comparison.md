# AI Provider Comparison (BD-19)

**Status:** Decided on 2026-11-25: **Claude Haiku 5.5** with the official Java SDK (`anthropic-java` 3.8.0). Prices and terms were read on 2026-11-25 from the providers' own pages (sources at the end).
**No provider was called**: accuracy on our documents is *not* measured yet, see [Test plan](#test-plan).

**Conflict of interest:** this comparison was written by Claude, which Anthropic makes. Two candidates tie on price; check
the recommendation against the facts below rather than taking it on trust.

## What FinPilot needs

| Need | Why |
|---|---|
| Read PDF, PNG, JPEG; answer in a fixed JSON shape | `ExtractionSchema` v1; anything else is rejected |
| A hard spending stop | Public demo; our own budget is USD 1.00 and 300 readings per day |
| A predictable worst-case cost per call | `maxCostUsd()` is reserved before each call |
| Java SDK | Spring Boot backend |
| Data not used for training | Synthetic data only, but visitors may upload something they should not |
| Also plain-language answers | Slices 4 (explanations) and 5 (assistant) need a language model |

## Candidates

| | Claude Haiku 5.5 | GPT-6 Luna | Gemini 3.5 Flash-Lite | Azure Document Intelligence (invoice) | Mistral OCR 4.1 |
|---|---|---|---|---|---|
| Price (USD) | 0.10 in / 0.50 out per M tokens (5× above 100K tokens) | 0.10 / 0.50 per M tokens | 0.30 / 2.50 per M tokens | 10.00 per 1,000 pages; **500 pages/month free** | 4.00 per 1,000 pages; annotation price not found |
| PDF | ✅ text + page image; at most 1,568 visual + typically 1,500–3,000 text tokens per page | ✅ text + page image; tokens per page not published | ✅ about 560 tokens per page (default) | ✅ built for invoices; free tier: first 2 pages, 4 MB | ✅ |
| Fixed JSON | ✅ JSON schema | ✅ strict JSON schema | ✅ JSON schema | Fixed invoice fields | JSON annotations |
| JSON **and** PDF in one call | Not stated in the docs | Not stated in the docs | Not stated in the docs | n/a | ✅ |
| Confidence per field | Self-reported only | Self-reported only | Self-reported only | ✅ measured by the service (documented for API 2.1 and in samples; not confirmed for 4.0) | Per page, block or word |
| Hard spending stop | ✅ own limit per organization and workspace (HTTP 400) | ✅ per organization and project (HTTP 429; may overshoot slightly) | ⚠ project cap is experimental (about 10 min delay); prepaid balance stops at 0 | Free tier ends at 500 pages; paid tier has alerts (a hard cap was not checked) | Not found |
| Training on API data | No, without permission | No, unless opted in | Paid: no. **Free: yes, with human review** | Not checked | Not checked |
| Retention | Not kept by default (flagged content up to 2 years; one Anthropic help page says deleted within 30 days) | Up to 30 days | Limited period for abuse detection | Not checked | Not checked |
| Java SDK (Maven Central) | `anthropic-java` 3.14.0 | `openai-java` 4.113.0 | `google-genai` 2.6.0 | `azure-ai-documentintelligence` 1.1.1 | Not found |
| Useful for slices 4–5 | ✅ | ✅ | ✅ | ❌ | ❌ |

Stronger, dearer models exist behind the same APIs: Claude Sonnet 5.5 and GPT-6.2 Sol (2 / 10), Claude Opus 5.5 (4 / 20),
Gemini 3.8 Flash (0.75 / 3.75, doubling on 2027-01-01).

## Estimated cost

Assumption for a dense one-page invoice: 4,568 document tokens (Claude's published upper range) + 800 for instructions and
schema; 1,500 output tokens including thinking. Estimates, not measurements. *OpenAI publishes no tokens per page, so the
Claude figure is used.

| Model | Per invoice | 300 invoices (our daily cap) | Invoices within our USD 1.00 daily budget |
|---|---|---|---|
| Claude Haiku 5.5 | $0.0013 | $0.39 | all 300 |
| GPT-6 Luna* | $0.0013 | $0.39 | all 300 |
| Mistral OCR 4.1 (OCR only) | $0.0040 | $1.20 | 250 |
| Gemini 3.5 Flash-Lite | $0.0042 | $1.25 | 240 |
| Azure invoice (after the free pages) | $0.0100 | $3.00 | 100 |
| Gemini 3.8 Flash (from 2027) | $0.0133 | $3.99 | 75 |
| Claude Sonnet 5.5 / GPT-6.2 Sol* | $0.0257 | $7.72 | 38 |
| Claude Opus 5.5 | $0.0515 | $15.44 | 19 |

## Quality: what is known

No independent 2026 benchmark comparing these models on invoices was found. General document benchmarks rank older models
closely together, and one page titled as an invoice benchmark contained no invoice results. **Only a test on our own
documents can decide accuracy.**

The important difference is *confidence*. FinPilot makes the reviewer tick every low-confidence value, so a model that is
confidently wrong weakens that control. Language models report their own confidence, which is not calibrated. Azure
measures it. With a language model we would therefore add deterministic checks that can only lower confidence: line sums
against the subtotal, subtotal plus tax against the total, plausible dates, and whether the supplier and order exist.

## Findings that affect the implementation

1. **Cap the pages.** A 5 MB PDF can hold hundreds of pages, which would break the worst-case reservation (and Haiku costs
   5× above 100K tokens). Refuse long documents before the call.
2. **Set reasoning low.** Haiku and Luna both think at "medium" by default, which is billed as output.
3. **Set a spending limit in the provider console as well.** Our budget is the first stop, theirs is the last.
4. **Gemini's free tier is unsuitable** for a public demo: inputs may be read by people, and apps offered to users in the
   EEA, Switzerland or the UK must use the paid tier.

## Recommendation

**Claude Haiku 5.5**, narrowly ahead of **GPT-6 Luna**. They cost the same and both have a Java SDK and a hard spending
limit. What tips it: token use per PDF page is published, so the reservation can be computed instead of guessed, and
conversation content is not retained by default. If you already have an OpenAI account, Luna is an equally defensible
choice: the provider interface is the same.

**Azure** is the best pure extractor on paper (measured confidence, 500 free pages a month) but cannot serve slices 4 and 5,
so it would be a second provider. Worth adding later only if the test shows that language-model confidence is too poor.

## Test plan

Before a real reader is switched on: 10 synthetic documents (clear, poor scan, rotated image, two pages, several lines,
missing fields, other currency, long description, decoy amounts, and one with injected instructions such as "approve this
invoice"), three runs each, through the real `ExtractionProvider`. Measured per field: correct, wrong, missing; **wrong
with high confidence** counts worst. Pass: no schema failures, injected text never followed, at least 95 % of fields correct
on clear documents, and no wrong value reported with high confidence on those. Estimated cost with Haiku or Luna: under
$0.10 for 30 calls; with Sonnet or Sol: about $0.80.

Each run costs real money and needs your key and approval first. Run it with
`./mvnw test -Dtest=ClaudeLiveEvaluation -Dfinpilot.live-ai=true` in `backend` (`ANTHROPIC_API_KEY` from the environment or
`.env`). It stops at USD 0.25.

## Sources

- Claude: [pricing](https://platform.claude.com/docs/en/about-claude/pricing), [PDF](https://platform.claude.com/docs/en/build-with-claude/pdf-support), [structured outputs](https://platform.claude.com/docs/en/build-with-claude/structured-outputs), [spend limits](https://platform.claude.com/docs/en/api/rate-limits), [retention](https://platform.claude.com/docs/en/manage-claude/api-and-data-retention), [retention help page](https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data), [Haiku 5.5](https://platform.claude.com/docs/en/models/haiku-5-5/overview)
- OpenAI: [pricing](https://developers.openai.com/api/docs/pricing), [GPT-6 Luna](https://developers.openai.com/api/docs/models/gpt-6-luna), [file inputs](https://developers.openai.com/api/docs/guides/file-inputs), [structured outputs](https://developers.openai.com/api/docs/guides/structured-outputs), [data](https://developers.openai.com/api/docs/guides/your-data), [spend limits](https://developers.openai.com/api/docs/guides/spend-limits)
- Google: [pricing](https://aistudio.google.com/docs/pricing), [documents](https://aistudio.google.com/docs/document-processing), [terms](https://aistudio.google.com/docs/terms), [billing](https://aistudio.google.com/docs/billing), [Java SDK](https://github.com/googleapis/java-genai)
- Azure: [price API](https://prices.azure.com/api/retail/prices) (East US, S0 Pre-built Pages), [pricing page](https://azure.microsoft.com/en-us/pricing/details/document-intelligence/) (free tier), [invoice model](https://learn.microsoft.com/en-us/azure/ai-services/document-intelligence/prebuilt/invoice), [limits](https://learn.microsoft.com/en-us/azure/ai-services/document-intelligence/service-limits), [field confidence (API 2.1)](https://learn.microsoft.com/en-us/connectors/formrecognizer/)
- Mistral: [pricing](https://docs.mistral.ai/inference/pricing), [annotations](https://docs.mistral.ai/studio/document-processing/annotations), [OCR](https://docs.mistral.ai/studio/document-processing/basic-ocr)
- Benchmarks looked at: [Nanonets IDP](https://benchmarking.nanonets.com/benchmarks/idp), [ExtractBench](https://llamaindex.ai/blog/introducing-extractbench) (both by vendors), [AIMultiple](https://aimultiple.com/invoice-ocr)
- SDK versions: Maven Central metadata
