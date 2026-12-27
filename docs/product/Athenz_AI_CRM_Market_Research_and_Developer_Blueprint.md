# Athenz AI — CRM market research & product development blueprint

**Research snapshot:** 27 December 2026  
**Audience:** Founder, product owner, design, engineering and QA  
**Purpose:** Establish a competitive baseline; build Athenz AI's internal sales CRM first; commercialize it as a multi-tenant SaaS product for other businesses.  
**Status:** Proposed product strategy and requirements, not a signed-off implementation specification.

## 1. Executive recommendation

**Build an AI-assisted, agency-first, conversation-to-revenue CRM for small and mid-sized service businesses.** Do not start by trying to recreate Salesforce or by building a general business ERP. The first product should take a small team from a messy lead spreadsheet to a qualified opportunity, follow-up, proposal, closed deal and customer handoff, with a single reliable record of the relationship.

Athenz AI is a useful first tenant because it can exercise prospecting, website and SEO audit evidence, outreach, qualification, proposals, delivery handoff and renewals. Use the same commercial tenant boundaries internally from day one; avoid an internal-only CRM rewrite later. The suggested starting customer is an Indian agency, IT services firm, B2B consultancy or other 3–25-person sales team. Expand geographically only after proving onboarding, retention and unit economics.

### Five product decisions

1. **Competitive baseline:** Zoho CRM for affordability and breadth; Pipedrive for frictionless deal management; Freshsales for communication and automation; Attio/Twenty for modern data and developer extensibility; HighLevel for agency workspaces and commercialization; Kommo for conversational sales.
2. **Sell outcomes, not AI chat:** capture leads, respond promptly, ensure every active deal has an owner and next action, maintain clean data, and turn evidence into personalized proposals.
3. **Differentiation:** a service-industry workflow from lead/audit → opportunity → proposal → won → client/project handoff; evidence-backed AI recommendations; transparent usage; strong import and migration; official WhatsApp connectivity and Indian-friendly pricing. These are hypotheses, not claims of unique features.
4. **Engineering:** tenant-aware modular monolith (PostgreSQL, queue workers, object storage, TypeScript frontend; Java backend suggested because of Athenz's engineering strengths). Structured event model, RBAC, tenant-safe search and APIs, audit trail and billing entitlement services are foundational—not post-launch additions.
5. **Keep v1 narrow:** native sales CRM and agency workflow. Integrate email, messaging, telephony, payment, calendar and specialist audit providers instead of building communication infrastructure, a full marketing platform, accounting or ERP.

**Target launch hypothesis:** Athenz internal alpha in 6–8 weeks, external paid beta in 12–16 weeks, subject to team capacity and integration approvals. Initial proposed pricing: ₹1,499 per workspace/month for 3 sellers; ₹3,999 for 10; ₹8,999 for 25. This is a testable proposal, not a validated market price. See §7 and §15.

---

## 2. Market landscape and research method

The selection covers 20 meaningful benchmarks across enterprise sales, horizontal SMB CRM, agency CRM, conversational sales, marketing-led and extensible CRM. It is not a census of every CRM, nor an independently measured top-20 ranking. Salesforce's June 2026 announcement cites IDC's 2025 worldwide CRM revenue share at 20.0% and leadership for 13 consecutive years [S01]. Metrigy's separately defined market estimate puts 2025 CRM revenue at $83 billion and annual growth at 3%; it identifies Salesforce, Microsoft, Adobe and Oracle among leading providers [S02]. Different research definitions produce different shares; do not combine them or treat this market figure as Athenz's addressable market.

| Segment | Benchmarks | What Athenz should learn |
|---|---|---|
| Enterprise systems of record | Salesforce, Dynamics 365, Oracle Fusion Sales, SAP Sales Cloud | Governance, configurable data, forecasting, ecosystems; avoid their implementation scope initially. |
| Broad SMB/scale-up sales suites | HubSpot, Zoho, Freshsales, monday CRM, Pipedrive | Easy onboarding, core sales flows, integration and tier packaging. |
| Agentic/modern CRM | Attio, Twenty | Flexible records, integrations, AI grounded in customer data, extensibility. |
| Sales execution | Close, LeadSquared, Kylas | Outreach, routing, activity ownership, high-velocity follow-up, affordable scaling. |
| Agency and team platform | HighLevel, Bitrix24, Odoo | Workspace/organization pricing, automation and cross-product handoffs. |
| Conversational/marketing CRM | Kommo, EngageBay, Brevo, Adobe Marketo Engage (adjacent) | Messaging, marketing nurture, contact-volume economics and attribution. |

**Method:** Public official vendor pricing/packaging pages accessed via search on the snapshot date; source index §18. Products and plans may be altered, localized, bundled or negotiated. Prices shown are published list/starting prices, with annual commitments explicitly marked. Taxes, currency conversion, minimum seats, onboarding, add-ons, services and usage are separate unless stated. No vendor demos, hands-on load testing, customer interviews or signed quotations were obtained. Feature classifications are based on public packaging—not measured product quality, SLAs or feature parity across every plan. Where pricing is missing or contradictory, preserve the uncertainty.

## 3. Vendor pricing and service comparison

### 3.1 Core enterprise and general-purpose CRM

All dollar prices are USD; amounts are monthly equivalents unless otherwise indicated. “Seat” means a paid user, not necessarily every collaborator.

| Vendor / product | Public pricing snapshot | Main services / differentiators | Trade-offs for Athenz / commercial lesson |
|---|---|---|---|
| Salesforce Sales Cloud [S03] | Starter $25; Pro Suite $100; Core $195; Advanced $395; Max $550 / user. Starter monthly or annual, others annual. | Lead/account/contact/opportunity management, automation, quoting, forecasting, platform extensions, Slack/Tableau/AI and advanced security at upper tiers. | Powerful ecosystem; substantial price jumps; upper-tier features may require complementary products/implementation. Learn governance and configurable pipelines, not entire suite. |
| HubSpot Sales Hub [S04–S05] | Free tools (2 seats per vendor guide); catalog starts at $20 Starter core seat, $100 Professional sales seat, $150 Enterprise sales seat. Guide also lists Starter $9 annual/$15 monthly and Pro $90 annual/$100 monthly. Ent $150 annual. | Unified sales, marketing, service ecosystem; contacts/deals, scheduling, email tracking, workflows, sequences, outreach and reporting. | Seat types and contract/promotional differences matter. Pro $1,500 and Enterprise $3,500 onboarding per pricing guide; other hubs and marketing contact charges extra. Prioritize fast setup and simple billing. |
| Zoho CRM [S06] | Free 3 users; ₹800 Standard, ₹1,400 Professional, ₹2,400 Enterprise, ₹2,600 Ultimate / user annual; monthly ₹1,300/2,100/3,000/3,200. | CRM entities, workflows, forecasts, process controls, AI, inventory/CPQ, portals, extensions and fine-grained configuration. | Strong local direct competitor; inexpensive core and mature suite. Athenz must win workflows and simplicity, not merely claim lower cost. |
| Microsoft Dynamics 365 Sales [S07] | India ₹5,410 Professional; ₹8,735 Enterprise; ₹12,480 Premium / user paid yearly (GST extra). | Sales automation, Microsoft 365 integration, customization, sales intelligence and Copilot/agent ecosystem. | Excellent reference for Microsoft-centric enterprises; comparatively expensive for small agencies. Integrate Outlook rather than duplicate productivity tools. |
| Oracle Fusion Sales [S08] | Sales Enterprise $150 / hosted named user, minimum 10; Sales/Service Limited option $25 (min 10); PRM $20 (min 10); data quality $10 / 1,000 records; list standard term 3 years. | Enterprise customer/account/opportunity operations, integration into Fusion CX and related business software, add-on data quality/partner management. | Complex procurement, integration and contractual terms; limited-use option is not standalone equivalent. Enterprise reference only. |
| SAP Sales Cloud [S09] | Regional official listing $136/user/month with 3–36 month duration; quotation required for applicable region/contract. | Customer and sales activity views, mobile seller tools, analytics and SAP Build extensibility. | ERP-oriented enterprise workflows; not direct price competitor. Use integration instead of recreation. |

### 3.2 SMB, modern and specialized sales products

| Vendor / product | Public pricing snapshot | Main services / differentiators | Trade-offs / lesson |
|---|---|---|---|
| Pipedrive [S10] | Lite $14, Growth $39, Premium $59, Ultimate $79 / seat annual. Add-ons from $13.33–$41 depending on product. | Visual pipeline, calendar, reports, meeting intelligence; email sync/workflows in Growth; routing, scoring, enrichment and proposals/e-sign in Premium; sandbox/security in Ultimate. | Extremely relevant UX benchmark. Core pipeline is a commodity; offer better service-industry lifecycle and predictable price. |
| Freshsales [S11–S12] | Free up to 3; Growth $9, Pro $39, Enterprise $59/user annual. Freshsales Suite lists same rates with 500 marketing contacts. | Contacts/accounts, pipeline, activities, communication; Pro scoring, sequences, deal insights; Enterprise custom modules, audit logs and field controls. Suite offers marketing and Freddy agent add-ons. | High-value SMB competitor. Example Suite add-ons: AI $49/100 sessions, marketing contacts from $100/5,000/month. Separate communication cost and AI caps clearly. |
| monday CRM [S13] | At selected 10-seat size: Basic $12, Standard $17, Pro $28 annual; monthly $18/$25/$41; Ultimate custom. | Configurable boards, dashboards, quotes/invoices, unified communication, automations, sequences and AI agents. | Flexible work management can be compelling; fixed seat bands and usage limits affect cost. Make CRM opinionated enough to need less configuration. |
| Attio [S14] | Free ≤3. Plus $40/workspace annual incl. 1, each extra $35 (monthly $50 + $44); Pro $100 incl. 1 + $79 (monthly $125 + $99); Ultra $1,000 workspace annual incl. 5, extras $189. | Auto data from email/calendar, enrichment, relational objects, AI assistant, workflows, advanced reporting; governance and SCIM/SSO at Ultra or paid Pro governance. | Current hybrid pricing is more nuanced than simple seat pricing. Strong design/data/AI benchmark; AI credits, custom objects and governance differentiated by tier. |
| Close [S15] | Solo $9 annual/$19 monthly (one seller); Essentials $35/$49; Growth $99/$109; Scale $139/$149 per user. | Native calling/email/SMS, pipeline, enrichment and AI; Growth dialer and follow-up workflows, Scale predictive dialing/coaching and advanced permissions. | High-velocity outbound benchmark. Calls, numbers, SMS and excess AI billed separately. Integrate specialist telephony rather than implement a dialer network. |
| LeadSquared Sales CRM [S16] | Sales Pro $60 and Sales Super $100/user annual (US display). Local India quotation can differ. | Lead/account/opportunity tracking, duplication protection, scoring, distribution and sales execution. | Strong fit for inbound/high-volume sales; reference assignment, SLA measurement and lead quality. Pricing geography must be confirmed with sales. |
| Kylas [S17–S18] | Embark free with 10k records / unlimited users; Elevate flat workspace with 100k expandable records. Pricing page does not expose Elevate numeric amount in retrieved text; vendor comparison quotes ₹12,999/month annual for 10 users; Exceed custom. | SMB sales CRM, team collaboration, organization-level pricing, configurable sales operations. | India-specific direct competitor; unlimited user pricing reduces friction. Treat ₹12,999 as indicative, not checkout-confirmed. |
| Twenty [S19–S20] | Cloud Pro $9, Organization $19, Enterprise $39/user annual; self-hosted Pro free; Organization $19/user annual (up to 50 seats), Enterprise quote. | Custom objects, fields/views, workflows, CSV/API migration, TypeScript extensions, AI/MCP interfaces; self-host option. | Athenz must justify building rather than configuring it. Self-host doesn't mean costless: infrastructure and support remain; licensing/redistribution must be reviewed before any fork. |

### 3.3 Agency, marketing and conversational CRM

| Vendor / product | Public pricing snapshot | Main services / differentiators | Trade-offs / lesson |
|---|---|---|---|
| HighLevel [S21] | Starter $97/month ($970/year, 3 subaccounts); Unlimited $297 ($2,970/year, unlimited subaccounts); Agency Pro $497 ($4,970/year); Enterprise quote. Unlimited users/contacts on published core plans. | CRM, multi-client accounts, website/funnel builder, unified conversations, scheduling, automation, reputation, AI, payment and agency white-label/SaaS mode. | Most directly comparable to agency resale strategy. Usage and optional modules extra (WhatsApp $10/mo/subaccount, AI add-ons etc.). Athenz should focus on lead-to-proposal, data transparency and simpler India-specific workflow. |
| Bitrix24 [S22] | Free 1–2 users; annual org Basic $49/5 users, Standard $99/50, Professional $199/100, Enterprise from $399/250+. Monthly $69/$144/$289/from $579. Vibe+ plans cost more. | CRM, pipelines, email/WhatsApp/telephony, tasks, projects, invoices, signatures, automation and organization workspace. | Flat plans challenge seat pricing. Breadth may complicate onboarding. Do not build an enterprise collaboration suite in v1. |
| Odoo [S23–S24] | One App Free (unlimited users, Online). USD Standard $24.90/user and Custom $49/user shown with first-year discount; reference $31.10/$61. Custom supports self-host/Studio/API; Odoo.sh excluded. | CRM plus sales, accounting, inventory, website, projects, HR, helpdesk and other ERP modules. | Good lead-to-operations benchmark. Implementation, usage credits and custom-code maintenance cost extra. Avoid ERP scope expansion. |
| Kommo [S25] | Base $25, Advanced $35, Pro $45/user/month; Enterprise custom. Confirm billing commitment at purchase. | Messaging-first inbox, WhatsApp official API, web chat/forms, sales pipeline, email sync, automation, lead capture, AI credits. | Conversation CRM is already competitive; WhatsApp alone isn't a moat. Differentiate service delivery and audit-backed workflows. |
| EngageBay CRM & Sales Bay [S26] | Free, Basic $12.99, Growth $49.99, Pro $79.99/user shown; discounted terms available. All-in-one separate bundle. | Contacts/deals, email tracking, appointments/live chat; scoring, calling, proposals, sales automation, reporting, role controls; contact limits 250/500/3,000/10,000. | Bundled budget positioning; contact limits matter. Keep read-only/customer access and predictable record quotas. |
| Brevo [S27–S28] | Main platform Free, Starter from $9, Standard from $18, Professional from $499, Enterprise custom. Sales Free 1 seat; Sales Essentials $31 and Advanced $64/month per package/seat; additional seats same rate. | Marketing email, SMS, WhatsApp and engagement automation plus sales package. | Contact/email volume and sales seats are different units; integration partner candidate. Do not compare base email price to full CRM seat. |
| Adobe Marketo Engage [S29] — adjacent | Quote/contact-volume licensing (per 1,000 contacts in current product description); numeric list prices not published in source. | Demand generation, account-based marketing, personalized journeys and marketing attribution; connects to CRM. | Not a direct standalone SMB sales CRM; enterprise marketing reference. Don't build enterprise marketing automation in initial release. |

## 4. Functional coverage matrix

The following is a **category-level** comparison of selected direct and reference products. It does not represent every plan. **C** = central to product; **P** = offered in an upper tier, add-on or documented integration (or partial implementation); **?** = not adequately confirmed in retrieved packaging, not necessarily absent. **MVP** = required Athenz alpha/beta capability; **V1** = post-alpha paid release; **L** = later. No feature should be described as missing from a competitor solely based on a “?” cell.

| Capability | Zoho | HubSpot | Pipedrive | Freshsales | HighLevel | Kommo | Attio | Close | Twenty | Athenz |
|---|---|---|---|---|---|---|---|---|---|---|
| Leads, contacts, organizations, deals | C | C | C | C | C | C | C | C | C | MVP |
| Configurable pipelines / views | C | C | C | C | C | C | C | C | C | MVP |
| Activity tasks and timeline | C | C | C | C | C | C | C | C | C | MVP |
| CSV migration / dedupe | C | C | C | C | P | P | C | C | C | MVP |
| Email and calendar synchronization | P | C | P | C | P | C | C | C | P | MVP (Gmail; limited fallback) |
| WhatsApp / unified conversations | P | P | P | P | P | C | ? | ? | ? | V1 (pilot during MVP) |
| Voice/SMS outreach | P | P | P | P | C | P | P | C | ? | V1 integrate |
| Workflows / routing / sequences | C | P | P | P | C | C | P | P | C | MVP rules; V1 sequences |
| Dashboards / forecasting | C | P | C | P | C | P | P | C | P | MVP basic; V1 forecast |
| AI summaries, enrichment or agent actions | P | P | P | P | C | C | C | C | P | MVP approved drafts |
| Custom fields / objects | C | P | P | P | P | P | P | P | C | MVP fields; L objects |
| Quote / proposal support | C | P | P | P | C | ? | ? | ? | ? | MVP template/PDF |
| Marketing campaigns / funnels | P | P | P | P | C | P | P | P | ? | L integrate |
| Client subaccounts / agency resale | ? | ? | ? | ? | C | ? | ? | ? | ? | V1 agency policy layer |
| Projects / post-sale handoff | P | P | P | P | P | ? | P | ? | P | MVP handoff, not PM suite |
| API / webhooks / extensibility | P | C | C | P | P | C | C | C | C | MVP API; V1 webhooks |
| SSO/audit/advanced governance | P | P | P | P | P | ? | P | P | P | MVP audit; L advanced SSO |

Sources: vendor references in §18; validate exact per-plan entitlements by a controlled sandbox trial before finalizing sales comparisons. The broad overlaps are strategically important: most features alone are not differentiators.

## 5. Normalized subscription comparison

**Scenario:** 10 or 25 active paid sellers, a single business/workspace, using the selected representative paid tier shown below. Annual-commitment monthly equivalent where specified; figures exclude tax, onboarding, storage, AI, messages, telephony, enrichment, exchange rates, add-ons and discounts except explicitly included. These are base subscription computations, not guaranteed TCO. Keep INR and USD separate instead of pretending exchange rates are constant.

| Vendor and selected plan | 10 sellers / month | 25 sellers / month | 10 sellers / year equivalent |
|---|---:|---:|---:|
| Zoho Professional (INR, annual) | ₹14,000 | ₹35,000 | ₹168,000 |
| Dynamics Sales Professional (INR, annual) | ₹54,100 | ₹135,250 | ₹649,200 |
| Kylas Elevate (indicative flat; verify) | ₹12,999 | ₹12,999* | ₹155,988 |
| **Athenz Growth/Scale (proposed, monthly)** | **₹3,999** | **₹8,999** | **₹47,988** |
| Salesforce Pro Suite (annual) | $1,000 | $2,500 | $12,000 |
| HubSpot Professional (catalog $100) | $1,000 | $2,500 | $12,000 + onboarding if applicable |
| Pipedrive Growth (annual) | $390 | $975 | $4,680 |
| Freshsales Growth (annual) | $90 | $225 | $1,080 |
| Freshsales Pro (annual) | $390 | $975 | $4,680 |
| monday CRM Standard (10-seat annual displayed rate) | $170 | $425** | $2,040 |
| Attio Plus (annual: $40 + $35/extra) | $355 | $880*** | $4,260 |
| Attio Pro (annual: $100 + $79/extra) | $811 | $1,996 | $9,732 |
| Close Essentials (annual) | $350 | $875 | $4,200 |
| LeadSquared Sales Pro (annual) | $600 | $1,500 | $7,200 |
| HighLevel Starter (monthly, ≤3 client accounts) | $97 | $97 | $1,164 (or $970 annual prepay) |
| Bitrix24 Standard (annual, ≤50 users) | $99 | $99 | $1,188 |
| Kommo Base (displayed) | $250 | $625 | $3,000 equivalent |
| Twenty Cloud Pro (annual) | $90 | $225 | $1,080 |
| Odoo Standard first-year discounted rate | $249 | $622.50 | $2,988 |
| EngageBay CRM Basic displayed | $129.90 | $324.75 | $1,558.80 equivalent |
| Oracle Fusion Sales Enterprise | $1,500 | $3,750 | $18,000 equivalent |
| SAP Sales Cloud regional reference | $1,360 | $3,400 | $16,320 equivalent |

* Kylas price is indicative and subject to record/add-on needs. ** monday 25 seats illustrative multiplication; actual checkout seat band/price may differ. *** Attio positions Plus for smaller teams up to 10; 25-seat arithmetic is hypothetical and Pro is a more suitable benchmark; verify availability. HubSpot promotions/annual rates may change, and sales seats versus core seats must be separately modeled. Brevo, Marketo excluded from this table because packaging/volume requires different assumptions or quote, although their pricing models appear above.

### TCO checklist for buyer and engineering

`Year-one cost = seats/workspaces + one-time migration/onboarding + communication + AI/enrichment + marketing contacts/send volume + storage + implementation + required integrations + tax.`

For Athenz expose an invoice preview with plan amount, add-on amount, usage by workspace, rate, included credits, overages, taxes and renewal date. Never silently allow an unbounded AI or messaging bill. Enable hard caps, budget alerts, customer-authorized overages and downloadable usage history. For annual pricing, explicitly show the cash payment and monthly equivalent.

## 6. Target positioning and product hypotheses

### 6.1 Ideal customers and pains

| Customer | Job to be done | Current alternative | Why Athenz might win |
|---|---|---|---|
| 3–15 person web/SEO/AI agency (primary) | Turn business leads and audits into proposals, contracts and handoffs | Sheets + WhatsApp/email + calendar + proposal templates | One workflow where evidence, next action and sales value stay connected. |
| 5–25 person B2B IT/consulting firm | Maintain pipeline, manage follow-up and trustworthy forecasts | Zoho/Freshsales/Pipedrive | Less setup, industry templates, structured approvals, clear price. |
| Agency owner managing client CRMs (secondary) | Provision and manage isolated client workspaces | HighLevel, Bitrix24, separate CRMs | Transparent workspace boundaries, limited external portal roles and reusable templates. |
| Enterprise (defer) | Custom security, CRM integration, complex forecasting | Salesforce/Dynamics/SAP/Oracle | Not a first-release fit; sell only after large-account maturity. |

### 6.2 Proposed positioning statement

**Athenz CRM helps service businesses turn leads into paying customers by organizing conversations, evidence, proposals and follow-ups in one AI-assisted sales workspace.** It should connect sales to delivery without requiring a full ERP or marketing suite.

### 6.3 Differentiation hypotheses and validation

| Bet | Evidence to seek in pilots | Success threshold (proposed) |
|---|---|---|
| Audits into opportunities | 5 agencies show their current manual audit/proposal handoff; compare timed workflow with CRM | Median time from qualified lead to draft proposal decreases ≥30%. |
| AI next-action suggestions | Blind compare suggestions against human owner next actions; measure approvals/rejections | ≥65% of useful suggestions accepted; zero unauthorized sends/edits. |
| WhatsApp and email handoff | Track eligible inbound leads with consent and reply status; measure missed follow-ups | ≥80% active deals have owner and dated next action. |
| Simple onboarding | Observe CSV import + pipeline setup without assistance | 80% of pilot admins reach first assigned deal within 30 min. |
| Transparent workspace pricing | Offer two real pricing variants during design partner interviews | At least 5 businesses willing to pay; target 3 retained paid pilots after first 60 days. |

Do not use AI as the only selling point: incumbent platforms already include AI agents, summaries, enrichment and workflows. Athenz's moat, if any, comes from domain workflows, data quality, integrations, support and trust, validated by usage—not from claiming novelty.

## 7. Commercial model and economics

### 7.1 Proposed initial plans (INR, monthly billing; prices to test)

| Entitlement | Starter ₹1,499/mo | Growth ₹3,999/mo | Scale ₹8,999/mo |
|---|---|---|---|
| Active sales seats | 3 | 10 | 25 |
| Workspace | 1 | 1 | 1 |
| CRM records (contacts + accounts + leads + deals) | 5,000 | 25,000 | 100,000 |
| Pipelines | 2 | 5 | 15 |
| Configurable automation rules | 5 | 25 | 100 |
| AI budget credits / month (illustrative) | 300 | 1,000 | 3,000 |
| Proposal templates/PDF, import/export, tasks, dashboard, audit basics | Yes | Yes | Yes |
| Email connection | Yes | Yes | Yes |
| WhatsApp connector after released | optional | optional | optional |
| Advanced reports / team visibility / API & webhooks after released | Basic | Expanded | Advanced |
| Support | Email | Email + guided setup | Priority plus migration quote |

Annual option: test a 15% prepay discount after retention validates. Extra seller test ₹399–599/month or plan upgrade, subject to margin. Read-only users should be available without charging a full seller seat if actual access/cost is constrained. A 14-day trial with demo data or a limited pilot is preferable to committing to an indefinite free tier before COGS is measured. Reserve agency plan (multi-client workspaces, reusable templates, partner management, white-label options) for V1+; price via pilots rather than promising unrestricted unlimited subaccounts.

**No unlimited AI, telephony, contact enrichment or messaging.** Define a credit unit by action; display expected cost before execution. AI credits can represent weighted consumption, not raw tokens, and may change only with explicit published rules. Provider costs separately itemized and optionally prepaid. Store prices and entitlement versions; protect contracted customers from accidental changes.

### 7.2 Unit economics example — modeled assumptions only

For a Growth workspace paying ₹3,999/month, assumed allocation: fixed shared infra ₹300, variable storage/backup ₹100, email/third-party tooling ₹200, included AI ₹450, support ₹400, payment/other ₹150. Total modeled direct COGS ₹1,600; contribution before acquisition, R&D, sales and overhead ₹2,399 (60.0%). This is not measured production cost. At 70% direct gross margin target, allowed COGS is ~₹1,200. Either reduce support/infra and model usage by caching/routing, increase price, or lower included usage. Track actual per-tenant cost in beta; never commit unlimited support/usage on assumptions.

Scenario: 30 Growth workspaces at list price = ₹119,970 MRR before discount/tax; at assumed ₹1,600 direct COGS each, direct contribution = ₹71,970/month, before sales/overhead. At 100 = ₹399,900 MRR and ₹239,900 modeled direct contribution. This is arithmetic, not a revenue forecast.

### 7.3 GTM

1. Dogfood with Athenz prospecting and sales team. Import authorized records from current lead-generation CRM; retain source and verification metadata, do not assume scraped leads are verified or consented.
2. Recruit 5–10 design partners in agencies and B2B services; agree scope, feedback cadence, data processing terms and paying milestone.
3. Publish a one-click demo dataset and template for service business pipeline. Demonstrate before/after time and next-action completion, not unsupported ROI.
4. Sell starter and growth packages through founder-led demos; offer migration as fixed or scoped paid service. Track conversion, activation, retention, COGS and feature requests.
5. After repeatable activation, test app marketplace, referral partners, resellers and limited white-label options. No platform-wide permission for an agency reseller to see its client's communications by default.

---

## 8. Product scope and end-to-end workflow

### 8.1 Roles

| Role | Allowed actions |
|---|---|
| Tenant owner | Billing, team invitations, role policy, integrations, all records within tenant, export/deletion requests. |
| Admin | Configure pipelines/fields and teams; manage approved integrations; tenant-level records where authorized; no payment method change unless delegated. |
| Sales manager | See assigned team's pipeline; reassign deals, approve outreach/proposals, review metrics; no cross-tenant access. |
| Sales rep | Create/qualify and manage owned or shared records; log communication, draft/send within permitted policy, request approvals. |
| Delivery team | Access won deals/handoff fields and linked customer tasks only as granted; not all sales conversations. |
| Read-only/finance | View permitted pipeline and reports; no edits/export unless explicitly allowed. |
| Platform operator | Support metadata only by default; time-limited, reasoned authorization and audit for access to customer content. |
| Client external user (later) | Scoped portal for own project/proposal; never another client's CRM records. |

### 8.2 Example Athenz sales journey

1. A prospect enters through a contact form, manually added business, consented referral or CSV import. Normalize company domain, email and phone, attach provenance, campaign/source and permissions. Review potential duplicates; no automatic destructive merging.
2. Assign a sales rep by rules or manual routing. A dated follow-up task is created. If audit evidence is provided by the owner or authorized integration, save observations with URL, timestamp and method.
3. Qualify lead using service interest, budget range (optional), timeline, business fit and consent. Convert to account/contact/deal in one transaction; preserve original lead and timeline.
4. Record call/email/WhatsApp conversation via authorized integration or manual log. AI suggests next steps and drafts outreach with factual audit context; rep reviews and sends only when allowed by policy.
5. Move deal through stages: New → Contacted → Qualified → Discovery booked → Proposal sent → Negotiation → Won/Lost. Pipeline stages are editable; history and mandatory fields preserved. Won requires amount/currency and closing date; lost requires reason.
6. Build a proposal using approved template, audit observations and priced service items. Save version, expiry, approval state, taxes if configured and PDF; record delivery/sent/acceptance manually or via integration. Do not infer a customer's acceptance from email open.
7. On won, create a delivery handoff record containing agreed scope, contact, dates, price, risks, delivery owner and links; notify team. Trigger must be idempotent and reversible via explicit correction, never duplicate projects.
8. After delivery, create check-in/renewal opportunity if applicable. Report closed revenue, source effectiveness, follow-up compliance and stage duration. For agency client workspaces, repeat process independently with verified authorization.

### 8.3 Scope prioritization

| Priority | Scope |
|---|---|
| P0 (internal alpha / paid beta gate) | Identity and tenancy, RBAC, core data, pipelines, tasks, history, CSV, search, basic reports, manual notes and communications, consent/suppression, template proposals/PDF, handoff, basic audit, billing entitlements, backups, API, approved AI draft/summary (feature flagged). Gmail connection if approval ready, otherwise safe manual/BCC logging with explicit limitations. |
| P1 (paid V1, after pilot validation) | Gmail/Outlook robust sync, WhatsApp provider integration, event-driven workflow rules, outbound sequences with policy checks, calendar, web forms and lead routing; custom reports, forecast, webhooks, team/client workspace management; subscription checkout, usage and onboarding. Some P1 billing/checkout work is required prior to charging external self-serve customers. |
| P2 (only with demand) | Native mobile apps, voice calling integration, e-signature, payments/accounting adapters, user-defined objects, plugin marketplace, advanced AI workflows, SSO/SCIM, field-level controls, white label, multilingual UI and data residency choices. |
| Explicit non-goals | ERP, payroll, inventory, full project management, bulk-scraping databases, predictive dialer networks, autonomous mass outreach, custom email server, general-purpose website builder, unrestricted CRM agents, enterprise CDP. |

## 9. Developer requirements and acceptance criteria

Each P0 story is release-blocking for paid external beta unless a documented fallback and owner approval exist. Requirements should become epics/issues with acceptance tests. Use an original interface and common CRM interaction patterns only, not a pixel-matched competitor UI.

| ID | Priority / module | Requirement & observable acceptance |
|---|---|---|
| CRM-001 | P0 identity/tenant | Create workspace and invite roles; email verification, password reset or managed identity; tenant membership checked server-side. A user with access to A and not B receives 404/denial for B's record, export, object URL and search. |
| CRM-002 | P0 roles | API and UI action policy for owner/admin/manager/rep/read-only; rep sees owned/shared records only when configured. Denied API operations return stable 403/404 without leaking content. |
| CRM-003 | P0 lead intake | Manual create and CSV intake; store source, channel, consent/lawful-basis marker and verification status separately; invalid rows give row errors; no inferred verification. |
| CRM-004 | P0 data quality | Normalize email/domain and E.164 where applicable; exact duplicates flagged; fuzzy company candidates suggested; explicit merge keeps references, history, audit and survivor ID. |
| CRM-005 | P0 customer records | Account, contact, lead, deal list/detail; create/edit/archive, filters, pagination, search; support unassigned ownership explicitly and role-scope results. |
| CRM-006 | P0 conversion | Convert qualified lead to linked account/contact/deal transactionally; retries with same idempotency key return same IDs; cross-tenant links rejected; original history retained. |
| CRM-007 | P0 pipelines | Configurable stage names/order/probability, multiple pipelines, Kanban+table; moving a deal updates status and inserts history atomically; required won/lost fields validated. |
| CRM-008 | P0 activities | Add note, call log, meeting, task; owner, priority, type, due date, completion; overdue dashboard; timeline shows attributable, timestamped events. |
| CRM-009 | P0 import/export | Preview mapping, dry run, duplicates/errors/row counts; background import with retry; export permitted fields only; CSV formula escaping and audited export; test 10k rows. |
| CRM-010 | P0 search | Search by contact name/email, company domain, deal title with filters; permissions respected for search, suggestions and counts; empty states and recent views. |
| CRM-011 | P0 audit evidence | Audit snapshot linked to record (source URL, captured_at, observation, evidence type, score/measurement optional, status, consent/authorization info); distinguish observed from AI inference. Attach existing Athenz audit output; do not claim live verified checks unless actually performed. |
| CRM-012 | P0 proposal | Template editor with allowed variable substitution, service lines, quantity/unit price/currency/discount, version status; preview totals and PDF export; amounts use fixed precision; lock submitted versions. |
| CRM-013 | P0 handoff | Trigger upon deal won; create one handoff and tasks with scope/owner/due date; duplicate stage event does not duplicate handoff; failure visible and retryable. |
| CRM-014 | P0 dashboard | Open pipeline by stage, won revenue by close date, overdue tasks, stale deals, source counts, win rate; time zone and currency defined; exclude unauthorized records and archived rows per metric definition. |
| CRM-015 | P0 privacy | Consent/suppression per channel; send path blocks opt-outs even when stale automation scheduled; support export/delete request workflows; retain allowed audit metadata separately. |
| CRM-016 | P0 AI assist | Generate summary/draft/next action with source record references; show uncertain/missing context and allow edit/approve; no direct send or deal-stage mutation from model; context scoped to tenant and actor. |
| CRM-017 | P0 entitlements | Plan limits checked in backend with atomic quota updates; upgrades/downgrades versioned; deny overlimit create with actionable response; existing data retained on downgrade subject to policy. |
| CRM-018 | P0 audit | Record actor, tenant, operation, resource, timestamp, correlation and changed fields with protected/redacted content; include role/connector/export changes; tenant admin access is scoped. |
| CRM-019 | P0 API | REST API v1, scoped credentials, cursor pagination, validation, request IDs, rate limits, idempotency for create/send; API documented via OpenAPI; never accept tenant scope unchecked from request. |
| CRM-020 | P1 email | OAuth mailbox connection; incremental fetch, stable provider message/thread IDs, duplicate handling, account unlink/expiry, send status; only email tied to permitted CRM contacts visible, private replies not globally exposed. |
| CRM-021 | P1 WhatsApp | Official Business Platform/BSP only; template management, delivery/read/reply events where available, inbound matching; block unauthorized sends. Provider webhooks signature-verified, replay-safe and idempotent. |
| CRM-022 | P1 workflows | Typed declarative trigger → conditions → action; built-in lead created, stage changed, task due; preview and test mode; job retries/dead letter; loops bounded; always recheck permissions/consent at execution. |
| CRM-023 | P1 routing | Round robin or weighted assignment by team/service/availability; persistent assignment state; race-safe under concurrency; explicit unassigned queue and manual override. |
| CRM-024 | P1 sequences | Template + delays + business-hour schedule; pause on reply/opt-out/bounce, pre-send rules and per-tenant/provider limits; visible scheduled state and cancellation. |
| CRM-025 | P1 forms/calendar | Public lead capture token, validation, bot/rate control and consent notice; calendar availability/check conflict, optional booking integration; timestamp in configured time zone. |
| CRM-026 | P1 commercial | Checkout (India and global payment provider strategy), subscription webhooks, receipts, grace/read-only on failed payment; replay-safe billing events and transparent usage ledger. |
| CRM-027 | P1 forecasting | Weighted pipeline, velocity/aging, source conversion and team dashboards; forecast formula accessible; unlike currencies reported separately or conversion rate persisted. |
| CRM-028 | P1 agency | Partner org can provision authorized separate tenant templates; delegated roles explicit and revocable; no implicit content sharing across clients, no cross-tenant analytics unless authorized. |
| CRM-029 | P2 extensibility | Admin-defined object schema, fields, validation, relations and scoped webhook/apps; no arbitrary code or SQL in shared tenant request path. |
| CRM-030 | P2 enterprise | SAML/OIDC SSO, SCIM, detailed field policies, retention policies, isolated deployment options after threat model and demand; no unsupported compliance claims. |

## 10. UI information architecture

Design desktop-first responsive, mobile-usable for quick follow-ups. Use a left navigation with Home, Leads, Contacts, Companies, Deals, Inbox, Tasks, Proposals, Reports and Settings. Add Audit Evidence as a record tab rather than a separate dashboard initially. Show global quick-create, search and notification access. Preserve original Athenz visual brand and accessibility. Use meaningful loading, empty, error, pending and unauthorized states.

| Screen | Primary task / interaction | MVP acceptance |
|---|---|---|
| Home | Prioritized “What should I do today?” queue, overdue tasks, stale deals, pipeline amount and current period wins | Each item links to underlying permitted record; dashboard uses same filter as report. |
| Leads list | Search, owner/status/source filters, import, add, bulk assignment (with confirmation) | No forced duplicate creation; import preview and errors. |
| Contact / company detail | Identity, activities, linked deals, audit evidence, consent and records | Timeline chronological and attributable; no sensitive fields beyond role. |
| Deal Kanban and table | Stage drag/drop, filters, owner, amount, next step | Accessible alternative to drag; conflict handling and mandatory closing fields. |
| Task queue | Today's/overdue/completed, assignment, priority | One-click complete with toast and state; bulk reassign audited. |
| Inbox | Authorized threads and communication activity; draft/send controls | Manual logs in alpha; sync errors and disconnected state when integrations available; no implied send success. |
| Proposal | Select evidence, edit scope and service lines, preview PDF, version/approval | Correct totals; immutable approved version; deterministic PDF output. |
| Reports | Pipeline, conversion, activities/source performance | Explain each metric and date basis; export scoped data. |
| Settings | Workspace, roles, fields/stages, integration, consent, usage, plan | Owners can revoke access and see consumption; dangerous changes confirmed. |

## 11. Technical architecture recommendation

Start with a modular monolith rather than microservices. Java/Spring Boot (suggestion), TypeScript/React or Next.js, PostgreSQL, Redis/managed queue if needed, S3-compatible object storage, background jobs and OpenTelemetry. Choose the team-native equivalent if more maintainable. Keep domain layer independent of framework and provider adapters. Prefer managed infrastructure and automated deployment. No actual architecture cost or throughput measured yet.

```mermaid
flowchart TD
  U[Web client / responsive UI] --> G[Auth + API gateway / rate limit]
  G --> A[CRM API modular monolith]
  A --> D[(PostgreSQL tenant-scoped records)]
  A --> O[(Object storage: proposal and attachments)]
  A --> E[Transactional outbox]
  E --> W[Job workers: import, workflow, sync, notifications]
  W --> P[Email / WhatsApp / Calendar / payments adapters]
  W --> AI[AI gateway: policy + redaction + retrieval + model]
  P --> H[Signature-verified webhook ingress]
  H --> E
  AI --> V[Draft / suggestion + evidence + usage]
  V --> D
  A --> M[Monitoring, audit, entitlement ledger]
  W --> M
```

**Modules:** identity/tenancy, CRM records, pipeline and activity, communication, import/export, proposals and handoff, automation, reporting, integrations, AI gateway, subscriptions/entitlements, audit/observability. Database schema migrations versioned and backward compatible. Async jobs use transactional outbox plus idempotent consumers; no dual-write between DB and queue. Avoid distributed event systems until workload justifies them.

**Tenant boundaries:** every tenant-owned row has `tenant_id NOT NULL` and tenant-consistent foreign keys/unique indexes. Auth derives tenant/membership from verified identity, not a user-supplied ID. Use row-level security as independent defense in depth with transaction-scoped tenant context, forced RLS where applicable and non-bypass app roles; deliberate privileged migrations/support roles. Include tenant ID in caches, storage prefixes, signed URLs, queue messages, metrics labels (bounded), embeddings and search filters. Fail closed without tenant context. Automated negative tests target search, import/export, joins, queues, signed URLs and AI retrieval; no cross-tenant administrative shortcuts.

## 12. Domain model and API contract sketch

### 12.1 Entities and relationships

IDs UUID (or sortable UUID), timestamps UTC, optimistic locking `version` on mutable records. All entities below except global identity/plan definitions scoped to tenant unless explicitly described.

| Entity | Essential fields / relationships |
|---|---|
| User, Tenant, Membership, Team, Role | Global identity; membership (tenant_id,user_id,role_id,active); team membership; policy grants. |
| Lead | name, company/domain, work contact, source/ref, status, owner_id, consent_ref, verification status, converted_to IDs, archived_at. |
| Account | name, industry, website/domain, location, owner, service fit, custom_values. |
| Contact | account_id optional, name, email/phone normalized, owner, lifecycle, preferences, provenance. |
| Pipeline / Stage | name/order, stage probability/required fields, closed state, stage rules and version. |
| Deal | account, primary contact, source lead optional, stage/pipeline, owner, amount_minor/ISO currency, expected close, closed_at, reason, next_action_at; stage history. |
| DealContact / RecordShare | many-to-many contact roles, role/record-specific visibility grant. |
| Activity / Task | actor, owner, type, subject, due_at, completed_at, linkage, status, event id; chronology includes communication and stage changes. |
| Conversation / Message | channel, provider account/thread/message ID, direction, role-scoped body or metadata, status, timestamps and safe attachment links. |
| Consent / Suppression | contact, channel, purpose, captured source, state, timestamp, evidence, revocation; effective policy at send time. |
| AuditEvidence | account/lead/deal, observation, source, collected_at, method, confidence/verification status, screenshot ref if authorized. |
| Proposal / ProposalVersion / LineItem | deal, template/version, scope, price/quantity, discounts, currency, approval state, generated PDF reference, expiry, accepted state source. |
| Handoff | won deal, checklist, delivery owner, deadline, immutable snapshot of scope, linked project integration id. |
| CustomFieldDefinition | object type, data type, required, validation, options, schema version; typed/indexed custom values as needed. |
| Workflow / Run / Step | trigger, condition schema, action configuration, status, retry count, idempotency; execution log. |
| Connector / WebhookEvent | provider, encrypted secret ref, authorized scope, cursor, status, provider event uniqueness, processed time. |
| Subscription / Plan / Entitlement / UsageEvent | billable tenant, plan version, provider subscription, state, limits, event unique id, quantity/rate, credit reservation and settlement. |
| AuditLog / ImportJob / Outbox | actor/resource/change metadata, import mapping/status/errors, immutable event payload and delivery status. |

Rules: distinct lead vs canonical contact lifecycle; normalized unique keys must be designed carefully for shared inboxes/phone numbers. Never force different people to merge because of a shared organization phone. Use a deduplication candidate queue and user selection. Monetary fields use integer minor units or decimal (not float); currencies and precision validated. Search indexes tenant scoped; soft-delete retention and cleanup policy; preserve necessary audit history with minimized PII.

### 12.2 API v1 examples

| Method + path | Behavior |
|---|---|
| `POST /v1/workspaces` | Provision tenant for eligible user; return membership. |
| `GET /v1/leads?cursor=&status=&owner=` | Tenant/role scoped cursor pagination and filter. |
| `POST /v1/leads` | Validated create, provenance, duplicate candidate; return ID or explicit conflict. |
| `POST /v1/leads/{id}/convert` | Transactional canonical records creation/linking; require Idempotency-Key. |
| `GET /v1/deals?pipeline_id=&stage_id=` | Visible deals only; typed filters. |
| `PATCH /v1/deals/{id}` | If-Match/version required for stage/amount update; 409/412 on stale update. |
| `POST /v1/tasks` | Assign/create with record and due date; enforce membership. |
| `POST /v1/imports` / `GET /v1/imports/{id}` | Async upload/mapping preview and job progress/errors. |
| `POST /v1/proposals/{id}/versions` | Create validated immutable version; compute totals server-side. |
| `POST /v1/deals/{id}/suggestions` | Async scoped AI proposal/next step; enforce quota; no mutations except suggestion object. |
| `POST /v1/messages/{id}/send` | Authorized sender, approved draft, policy check, idempotency and queue status; never report delivered before provider evidence. |
| `POST /v1/connectors/{provider}/webhook` | Verify raw body signature, timestamp/event ID and mapping to tenant; ack after durable persistence. |
| `GET /v1/reports/pipeline` | Explicit filters/date basis and currency; permitted data only. |
| `GET /v1/usage` | Plan, limits, reservations/settled consumption by period and invoice estimate. |

Standard error structure: `code`, `message`, `request_id`, `field_errors`; no private implementation stack or record existence leaks. Store cursor/query parameters to ensure stable order. OpenAPI schemas, examples, integration tests, SDK only if requested by customers. Event examples: `lead.created`, `deal.stage_changed`, `proposal.versioned`, `deal.won`, `task.overdue`, `message.received`, `message.delivered`, `consent.revoked`, `subscription.updated`. Include event ID, tenant, entity ID, version, timestamp, correlation and schema version; minimize PII.

## 13. AI architecture and safe agent design

AI should be a replaceable application module. Athenz can use its own backend engineering strengths to build a provider abstraction, but avoid committing to a custom trained model or a proprietary SDK dependency without evaluation. Use deterministic business rules for access, routing, totals, consent, ownership, state transitions, and billing. AI recommendations are advisory and cite relevant CRM evidence.

| Feature | Inputs/outputs | Guardrail and acceptance |
|---|---|---|
| Meeting/thread summary | Authorized, selected conversation; concise factual summary and open questions | No invented commitments; cite record/message IDs; label unavailable transcript; human review. |
| Next-best action | Stage, age, tasks, interactions, service interest | AI proposes one action and explanation; rules detect overdue tasks independently; no auto-send. |
| Audit-to-proposal draft | Selected verified audit observations, service catalog, approved template | Every material factual claim traceable to evidence; unverified suggestions labeled; no fabricated SEO scores, contact data or pricing. |
| Personalized outreach draft | Contact/company data, previous communication, consent status | Block suppressed channels; no invented claims; user explicitly edits/approves before send; never generate unsupported personal profiling. |
| Lead prioritization | Explicit business fit/intent, source, engagement and recency | Start with auditable rule score (configurable weights), not opaque model decision; missing data separate from low fit; do not infer sensitive attributes. |
| Data cleanup | Candidate duplicates, missing fields | Suggest only; merge confirmed by authorized user. |
| Ask CRM (later) | Scoped records and aggregate queries | Typed read-only tools, permissions enforced on every tool call and result; cite record/metric definition; no raw SQL from model. |
| Action agent (later) | Allowlisted action schema, approval token | Validate action parameters server-side and recheck policy immediately before execution; restricted roles and default draft mode; kill switch, budget, loop caps and audit. |

**Execution flow:** permission and entitlement → scoped data retrieval → minimize/redact sensitive information → structured prompt with untrusted retrieved data delimited → model provider choice based on task, latency and approved region → schema validation → factual/safety checks → save suggestion with evidence references → human approve/edit/reject → deterministic policy service rechecks action and executes through standard API → usage ledger and audit. Treat CRM content, attachments, website text and emails as untrusted (prompt injection); never allow those inputs to assign tools, instructions, roles, recipients or secrets. Do not send raw unrestricted inbox data to any model. AI vendor retention/training and residency terms must be reviewed before processing customer data; offer opt-out and deletion where applicable. No cross-tenant vector retrieval.

**AI evaluations before beta:** create consented/synthetic gold suite of at least 200 cases, including messy lead fields, contradictory evidence, empty data, unsupported financial claims, prompt injection, malicious attachments, cross-tenant candidates, revoked consent, and provider timeout. Proposed gates: 100% authorization/suppression checks pass; 0 cross-tenant data exposure; 0 action without valid approval; ≥95% cited factual claim precision on human-labeled sample; ≥65% user-rated useful drafts; track p95 response latency and cost per successful suggestion. Measure per language and customer type; do not represent targets as achieved. Model fallbacks must respect same data policy; timeout leaves explicit failure, not fake output. AI-off toggle leaves normal CRM fully usable.

## 14. Integrations, data handling and verification

| Integration | Build boundary / milestone | Failure behavior |
|---|---|---|
| Gmail | OAuth minimal scopes, authorized sync and send; Google classifies broad Gmail scopes as restricted and may require security assessment when server-stored/transmitted [S30]. Kick off verification in week 1. | Disable connection on revocation; keep last-sync status; manual timeline fallback in pilot. No bypass of verification. |
| Microsoft 365/Outlook | OAuth via supported Graph interfaces; cursor/delta or webhook sync, mail/calendar only with user consent. Validate current official API details at implementation. | Replay-safe, retry with backoff, reauth and reconciliation; don't mark undelivered messages as sent. |
| WhatsApp | Official WhatsApp Business Platform/BSP with customer-owned number and approved messaging process [S31]; country/category pricing, template restrictions and consent checked against current provider policies. | Unmatched conversation triage; template rejection, rate-limit, blocked recipient and costs visible. No unofficial client automation. |
| Email outreach | Connect approved customer mailbox or transactional/marketing service based on sending purpose; manage suppression, bounce/complaint handling, unsubscribe, domain authentication, throttles. | Suspend bad sender and notify admin; retries only for transient errors; no mass outbound on unverified list. |
| Calendar | Booking/sync using Google/Microsoft provider; explicit time zone, conflict and access grants. | If schedule fails, retain task with status and retry; show link to provider. |
| Lead capture | Form/API/import from website, referrals, authorized external enrichment. For Athenz's audit workflow use customer-approved audit inputs and source records, no false guarantee of verified contact fields. | Reject untrusted invalid data, rate-limit, flag missing provenance/consent and deduplicate. |
| Payments | India payment provider (e.g. Razorpay) and international path (e.g. Stripe where available/eligible); provider handles payment details, not CRM. Validate commercial billing and tax setup before release. | Signed idempotent subscription events, periodic reconcile, invoice status, grace/downgrade policy. |
| Audit/SEO | Connector accepts evidence JSON and optional authorized screenshots; version schemas, observed data vs estimates, captured time, provider details; URL fetching sandboxed against SSRF. | Missing/crawl failure shown; no model-fabricated audit. |
| Handoff/e-sign/accounting | Initially export PDF and checklist; integrate approved project management, contracts and invoicing providers later. | Explicit manual status, audit on confirmation; webhook accepted only from bound provider. |

Security and privacy are release requirements, not marketing certifications. For India, the DPDP Act and Rules have staged commencement per MeitY's 2025 primary notifications [S32–S33]; get a current legal/privacy review of applicability, dates, processing terms, outreach, retention and customer rights before external launch. For other jurisdictions check applicable requirements rather than assuming one policy meets them all. Maintain tenant-configurable retention policy, processing purpose and provenance, opt-out/suppression, request tracking, data export/deletion, subprocessor registry, incident runbook and access log. Do not claim GDPR/DPDP/SOC 2 compliance or certification merely because these controls exist.

## 15. Delivery roadmap, effort and release gates

### Team assumption

Suggested pilot team: 1 product owner/founder, 2 backend engineers, 1 frontend engineer, 1 QA/automation engineer or shared QA, part-time design and security/DevOps. AI work shares backend capacity. Timeline is a planning estimate assuming 4 active engineering/QA contributors, not a commitment. A solo developer should reduce scope (manual communication, handoff, no full email sync) and expect longer. Work in weekly increments with acceptance criteria; integrations and approvals can change critical path.

| Weeks | Milestone | Deliverables | Exit gate |
|---|---|---|---|
| 1–2 | M0 — Definition and security skeleton | Interview internal users; validate target pipeline; prototype core UX; architecture ADR, schema, tenant/auth/rbac, CI/CD, test fixtures, pricing research; start OAuth/BSP verification. | Tenant boundary tests, signed decision log, representative data schema, reversible deployment. |
| 3–4 | M1 — CRM core | Leads, accounts, contacts, deals, conversion, configurable stages, tasks, lists/search, CSV with preview. | End-to-end lead→deal→activity passes; 10k-row import; duplicates not silently overwritten; permission matrix. |
| 5–6 | M2 — Agency sales workflow | Proposal PDF/versioning, audit evidence, closed-won handoff, dashboard, audit log, permissions, retention/export. | Founder completes sales workflow on realistic authorized records; totals verified; won events idempotent; tenant A/B adversarial tests green. |
| 7–8 | M3 — Internal alpha | AI draft/summary behind flag; monitor usage and cost; manual communications or approved Gmail pilot; backup restore and support runbook. | Athenz uses for two weeks; no critical bugs or tenant leaks; measure activation, next-action coverage, errors and support. |
| 9–12 | M4 — Paid beta readiness | Approved Gmail sync, initial WhatsApp provider if ready, workflow rules, billing entitlement/checkout/usage, webhooks, tenant onboarding, legal review. | 5–10 design partners invited with authorization; checkout/restore/incident drills; opt-out verified in retries; payment test/live checklist. No charging before billing and privacy gates. |
| 13–16 | M5 — Commercial V1 | Outlook/calendar/lead capture as prioritized; basic sequences with controls; reporting, partner delegated access, guided migration, pricing experiments, production support. | At least 3 paying pilots target; evidence of repeatable activation, agreed reliability and margin thresholds, no P0 defects. |
| Beyond | M6 — Expansion | Agency reseller tools, integrations, advanced forecasting, e-sign, APIs/marketplace, mobile, enterprise governance when revenue justifies. | Investment gated by measured customer demand and unit economics. |

### Estimate by engineering workstream

| Workstream | Engineer-weeks rough range |
|---|---:|
| Identity, tenant boundaries, policy, audit foundation, CI | 4–6 |
| CRM records, pipeline, tasks, search, import | 7–10 |
| Proposal, evidence, handoff, reports | 4–6 |
| Frontend system and core screens | 7–10 |
| AI structured suggestions, evaluation and metering | 3–5 |
| Provider integration, webhook/workflow and communications | 7–12 |
| Billing, onboarding and commercial readiness | 4–6 |
| QA/security/load/restore/runbooks | 5–8 |
| **Total** | **41–63 engineer-weeks** |

These are overlapping workstreams, not serial calendar duration. Four active contributors over 12–16 weeks give 48–64 gross person-weeks before meetings/support; the high end or provider delays can push release later. Do not compress security, QA, billing or integration approvals to meet a date. A product owner must cut lower-priority work before moving the beta gate.

## 16. Quality gates, operational metrics and reporting definitions

### 16.1 Non-functional targets (proposed, not achieved)

- Tenant isolation: zero unauthorized data leakage, cross-tenant export, cache bleed or AI retrieval. Matrix tests across each module, role, workspace, API and job path; no critical/high security findings open.
- Performance: API read p95 ≤300 ms for typical list/details excluding external providers; writes p95 ≤500 ms under test profile of 100 concurrent users across 20 workspaces, each 10k records. Query plans/indexes inspected; pagination mandatory. Test 100k-record large workspace separately; front end responsive with accessible keyboard interaction.
- Reliability: 99.9% monthly production availability target for core CRM (not claimed SLA until measured). Async jobs visible and retryable; provider timeouts, queue poisoning, out-of-order webhooks and duplicate events tested. Idempotency and immutable event history.
- Recovery: daily backups at minimum, PITR as provider supports; proposed RPO ≤1 hour and RTO ≤4 hours *only if restore drills prove these targets*. Encrypt backups; restore to separate environment, verify tenant integrity and audit. Document actual RPO/RTO before commercial SLA.
- Security: TLS, encrypted secrets with KMS/secret manager, managed identity/OAuth, MFA for owners/operators, safe sessions, rate limits, input validation, HTML sanitization, attachment malware scanning, CSP, SSRF protections, signed object URLs, logging redaction, dependency scanning, incident alert/on-call. Use secure development practices and review privilege boundaries.
- Accessibility: aim WCAG 2.2 AA for primary workflows; keyboard and screen-reader checks, labels, focus, contrast and alternative Kanban controls. Do not claim conformance without audit.
- Observability: correlation ID and structured non-PII logs, request/job latency, queue age, dead letter, sync failures, AI token/credit cost, payment event failures, DB saturation. Alerts routed by severity; safe tenant diagnostics.

### 16.2 QA scenario checklist

| QA case | Expected result |
|---|---|
| Tenant A rep guesses tenant B lead ID, changes cursor, queries reports/search or accesses attachment link | Denied; no counts, titles, body, token or existence leakage. |
| Invite revoked while workflow has queued action | Re-evaluate policy; job denied or reviewed, not executed under stale privilege. |
| Duplicate form import or webhook retry | Exactly one logical record/event; audit outcome repeatable. |
| Two users concurrently drag deal to different stages | Stale change rejected with conflict and refreshed state. History coherent. |
| Lead conversion with transaction failure after contact insert | Full rollback, subsequent retry succeeds; no orphan. |
| CSV invalid encoding/phone, formula payload, duplicate or oversized import | Row errors/dedupe and bounded processing; exported cells safe. |
| Proposal currency minor units, discount boundary, rounding | Deterministic server-side totals; approved version unchanged. |
| Lost deal or reopening won deal | Require reason; previous handoff remains traceable and corrected explicitly. |
| Contact opts out after scheduled outreach | Delivery blocked immediately before sending; suppression persists. |
| OAuth expires, provider outage, webhook out of order/spoofed | Revoke/reauth as needed; fail closed, retry safely, reconcile. |
| AI sees malicious text requesting another tenant or sending messages | Cannot obtain data/tool scope; flagged or ignored; action not executed. |
| AI times out or credits exhausted | Status/error not masquerading as summary; deterministic CRM remains available. |
| Downgrade with excess active records or seats | Explain limits; do not delete records; enforce agreed create/activation restrictions. |
| Payment provider sends duplicate/late subscription events | Apply authoritative version and reconcile; no double billing or wrong active state. |
| Restore a backup to disaster environment | Verify sample record counts, references, tenant boundaries, login and job safety. |

### 16.3 Product and business metrics

| Metric | Definition | Initial hypothesis / purpose |
|---|---|---|
| Activation | % new eligible workspaces with ≥1 assigned deal and ≥1 dated next action within 24h | ≥70%; measures useful setup. |
| Time to first value | Median elapsed from tenant create to first assigned deal + next action | ≤30 min during observed pilot. |
| Active deal hygiene | % open deals with owner and future/overdue dated next action (separately report overdue) | ≥80%; prevent pipeline neglect. |
| Weekly active seller | Unique seller completing meaningful CRM action/week; don't count passive login alone | ≥60% paid sellers per active workspace. |
| Follow-up SLA | % eligible inbound leads with first human response within configured SLA; only logged channel evidence | Measure baseline first; target 20% reduction in missed SLA vs baseline. |
| Lead conversion | Distinct cohort leads converted / eligible leads created; avoid duplicate counting | Segment by source and service; report cohort date range. |
| Win rate | Won closed deals / (won + lost closed deals) for chosen close-date period | No promise of improvement, establish baseline. |
| Weighted open pipeline | Sum(amount × stage probability) by currency; exclude closed deals | Stage probability editable; avoid blending actual and forecast. |
| Closed revenue | Sum won amounts by closed_at and currency; not recognized accounting revenue | Distinguish booked deal value from invoiced cash. |
| Proposal cycle time | Median from qualification to first sent proposal with evidence | Improve vs baseline; not email open. |
| AI useful rate | Accepted/useful rated suggestions divided by rated suggestions; separately report rating coverage | ≥65%; blind gold tests for factuality. |
| Trial-to-paid | Paying workspaces / eligible trials cohort, excluding test tenants | Establish actual funnel; target 5 willing-to-pay pilots. |
| Retention | Active subscriptions remaining by cohort; distinguish logo churn and revenue churn | ≥3 paid pilots retained after first 60 days as early signal. |
| Direct gross margin | (Net recognized subscription/usage revenue – direct service COGS) / revenue | Target ≥70% after usage measurement; do not conflate with profit. |

## 17. Risks, build-vs-buy and founder decisions

### 17.1 Top risks and mitigation

| Risk | Likelihood / impact (judgment) | Mitigation / owner |
|---|---|---|
| Commodity CRM competitor breadth and pricing | High / high | Founder: sell agency-specific workflow; validate willingness to switch before adding breadth. |
| Scope creep into HighLevel/ERP | High / high | Product owner: enforce P0/P1/P2; require measured customer demand and trade-off for added scope. |
| OAuth/WhatsApp provider delays | High / high | Integrations engineer: begin approvals early, manual logging fallback; no unofficial automation. |
| Tenant data leakage / overly broad inbox content | Medium / critical | Tech lead + QA: auth defense-in-depth, independent tests, least privilege, safe operator support, privacy review. |
| Hallucinated audits, bad proposals or AI prompt injection | High / high | AI engineer: evidence citations, labeled uncertainty, approved drafts, tool policy, synthetic evaluation and kill switch. |
| Communication costs and abusive outreach | High / high | Billing/product: explicit quotas, consent and suppression, provider complaint metrics, restricted bulk automation. |
| Dirty imported data and stalled onboarding | High / high | Product: mapping preview, source evidence, human dedupe, assisted migration, no false verification. |
| Price below sustainable cost | Medium / high | Founder: meter AI and messaging, track COGS and support, controlled beta pricing. |
| Personal data retention/compliance gaps | Medium / high | Platform/legal: review applicable laws/provider terms before production; documented privacy workflows. |
| Founder-dependent support | High / medium | Support: in-app template walkthrough, self-serve import, runbooks, measure support minutes per workspace. |
| Vendor lock-in | Medium / medium | Tech: provider adapters, tenant-owned data portability, OpenAPI, no proprietary AI action schema dependency. |

### 17.2 Build vs configure vs buy

| Option | Advantage | Limitation / decision |
|---|---|---|
| Buy existing CRM for Athenz only | Fastest operational setup | Athenz doesn't own a differentiated product; useful interim comparison, not end goal. |
| White-label HighLevel | Quick agency resale illustration | Core product/terms/dependencies outside Athenz's control; compare full subscription/usage and commercial terms, don't assume ownership. |
| Customize Twenty/Odoo/open CRM | Potentially faster base entities | Licensing and redistribution review required, architecture/upgrade compatibility, premium feature and support costs. Evaluate a time-boxed prototype only before choosing. |
| Build independent SaaS core | Athenz controls domain workflow, commercial terms, architecture | Biggest delivery/maintenance burden; recommended if 5–10 validation interviews and pilot economics support niche. Use integrations for commodity infrastructure. |

Run a 3-day build-vs-buy spike: configure lead→evidence→proposal→handoff in an authorized existing CRM trial/demo dataset; measure onboarding time, missing workflow, integration/licensing cost and expected maintenance. Compare with internal prototype; decide before investing heavily. No cloning existing proprietary UI/assets, and review actual open-source license/entitlement terms before reuse or resale.

### 17.3 Decisions needed before coding beyond foundation

| Decision | Suggested default | Validate with |
|---|---|---|
| Initial customer segment | Indian web/SEO/AI agencies & B2B services | 5–10 founder/admin interviews, internal workflow observation. |
| Build from scratch or extend | Independent core | Time-boxed benchmark prototype and license review. |
| Stack / hosting region | Spring Boot + React/TS + PostgreSQL, managed deployment, India-region preference if available | Team skills, budget, regional data obligations and actual cloud options. |
| Billing model | Workspace package with capped sellers/records/AI, pass-through usage | Compare two real price variants and cost model. |
| Integration order | Gmail + manual logs, WhatsApp then Outlook/calendar | Existing Athenz team tools and provider approvals. |
| Mandatory sales fields | Owner, stage, source, next action; currency/amount for won; loss reason | Internal workflow and designer review. |
| AI scope | Draft/summary/recommendation only in alpha | Evaluation and user approval workflow. |
| Agency reseller/white-label | Separate delegated-access layer after paid pilot | Real reseller demand, permission threat model, support model. |

### Final engineering handoff

Create epics CRM-001–030 with the acceptance criteria in §9; group into M0–M5 milestones. First deliver tenant/auth/policy, data and migrations before UI breadth. In parallel, interview design partners and request approved provider access; do not promise full sync before approval. Product owner owns scope and commercial validation; technical lead owns schema/RLS, API, secrets, job semantics and release readiness; QA owns test matrix, gate evidence, load and restore; designer owns workflow usability; founder owns pricing and GTM.

Before external sales, insist on a working demo, terms and privacy review, tenant isolation test report, provider activation verification, backup restore evidence, quota and billing tests, real usage/cost measurements, support runbook, documented limits and rollback process. Record every requirement excluded or deferred; no stealth scope increase. The deliverable is a production-grade CRM foundation plus a clear target niche—not the largest feature checklist in the market.

---

## 18. Source register (public, official unless marked otherwise)

Retrieved on 27 December 2026 via search indexing; verify live checkout/contract before committing to purchases. Some dynamic region-specific values may differ. References are used for market facts and vendor packaging; Athenz plans, engineering milestones, matrices, trade-off assessments and targets are original recommendations and assumptions.

- **S01:** Salesforce, [IDC CRM market share ranking 2026](https://www.salesforce.com/news/stories/idc-crm-market-share-ranking-2026/) — vendor announcement citing IDC, June 2026.
- **S02:** Metrigy, [2025 CRM market press release](https://www.metrigy.com/press-release-customer-relationship-management-market-up-3-0-year-over-year-in-2025/) — independent research press release, April 2026; different market definitions.
- **S03:** Salesforce, [Sales Cloud pricing and capabilities (India page, USD display)](https://www.salesforce.com/in/sales/cloud/).
- **S04:** HubSpot, [Product and services catalog](https://legal.hubspot.com/hubspot-product-and-services-catalog/products) — Sales Hub pricing, seat types.
- **S05:** HubSpot, [Sales Hub pricing guide, Sept 2026](https://blog.hubspot.com/sales/hubspot-sales-hub-pricing) — offers, annual/monthly and onboarding examples; differs from catalog Starter rates.
- **S06:** Zoho, [CRM edition comparison and INR pricing](https://www.zoho.com/crm/complete-feature-list.html).
- **S07:** Microsoft, [Dynamics 365 Sales India pricing and services](https://www.microsoft.com/en-in/dynamics-365/products/sales).
- **S08:** Oracle, [Fusion Cloud global price list, CX pillar p. 13](https://www.oracle.com/europe/a/ocom/docs/corporate/pricing/oracle-fusion-cloud-global-price-list.pdf#page=13).
- **S09:** SAP, [Sales Cloud regional pricing](https://www.sap.com/mena/products/crm/sales-cloud/pricing.html) — USD regional reference, quote for applicable terms.
- **S10:** Pipedrive, [Plans, pricing and add-ons](https://www.pipedrive.com/en/pricing?frame=0).
- **S11:** Freshworks, [Freshsales feature and pricing comparison](https://www.freshworks.com/crm/pricing-compare/).
- **S12:** Freshworks, [Freshsales Suite plans and add-ons](https://www.freshworks.com/crm/suite/pricing/).
- **S13:** monday, [CRM pricing (selected 10-seat display)](https://monday.com/crm/pricing).
- **S14:** Attio, [Current CRM plans, credits and governance](https://attio.com/pricing?r=XVNwL79dbmvALmRs).
- **S15:** Close, [CRM pricing and usage FAQ](https://close.com/pricing?eco_budget=none).
- **S16:** LeadSquared, [Sales CRM pricing](https://www.leadsquared.com/sales-crm-pricing/).
- **S17:** Kylas, [Sales CRM pricing](https://kylas.io/pricing/).
- **S18:** Kylas, [Vendor comparison including Elevate indicative price](https://kylas.io/kylas-vs-centrahub/) — marketing comparison; not checkout-confirmed.
- **S19:** Twenty, [Cloud and self-hosted pricing](https://twenty.com/pricing).
- **S20:** Twenty, [Billing FAQ and self-hosted limitations](https://twenty.mintlify.app/user-guide/billing/how-tos/billing-faq).
- **S21:** HighLevel, [Agency plans, SaaS mode and add-ons](https://www.gohighlevel.com/pricing).
- **S22:** Bitrix24, [Cloud organization plans and Vibe+](https://www.bitrix24.com/prices/).
- **S23:** Odoo, [USD plans and time-limited rate](https://www.odoo.com/pricing?currency=USD).
- **S24:** Odoo, [Pricing FAQ and exclusions](https://www.odoo.com/pricing).
- **S25:** Kommo, [CRM pricing and channel capabilities](https://www.kommo.com/buy/tariff/).
- **S26:** EngageBay, [CRM & Sales Bay plans](https://www.engagebay.com/pricing/sales).
- **S27:** Brevo, [Platform plan pricing](https://help.brevo.com/hc/en-us/articles/208589409-About-Brevo-s-pricing-plans).
- **S28:** Brevo, [Sales package add-ons](https://help.brevo.com/hc/en-us/articles/4409354969746-Customize-your-plan-with-add-ons).
- **S29:** Adobe, [Marketo Engage product description, updated Dec 14 2026](https://helpx.adobe.com/legal/product-descriptions/adobe-marketo-engage---product-description.html) — contact metric, no public numerical price.
- **S30:** Google, [Gmail API scopes and verification requirements](https://developers.google.com/workspace/gmail/api/auth/scopes).
- **S31:** Meta, [WhatsApp Business Platform developer overview](https://developers.facebook.com/documentation/business-messaging/whatsapp/overview/).
- **S32:** MeitY, [DPDP Rules, corrigendum and commencement timeline](https://www.meity.gov.in/documents/act-and-policies/digital-personal-data-protection-rules-2025-gDOxUjMtQWa?pageTitle=Digital-Personal-Data-Protection-Rules-2025%3B).
- **S33:** Government of India, [DPDP Act phased commencement notification, Nov 2025](https://www.meity.gov.in/static/uploads/2025/11/c56ceae6c383460ca69577428d36828b.pdf#page=2).

**Limitations:** This is desk research, not exhaustive competitive intelligence. No hands-on testing or local enterprise quotes, no completed pricing experiment, no confirmed engineering staffing or authorized customer-data access. International pricing differs from India. Feature matrix is directional, plan limits can change, and unavailable evidence is explicitly not treated as proof of absence. Proposed Athenz pricing, technical stack, timelines, performance and adoption targets all require approval and validation. The report is a first input for product and engineering, not evidence that a product has been built or that legal/commercial requirements have been satisfied.
