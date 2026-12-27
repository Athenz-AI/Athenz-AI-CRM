# External access and release register

All entries are pending. No application, provider contact, account provisioning, data transfer, payment, deployment or spend is authorized by this register. Local synthetic fixtures do not establish sandbox or live verification. Begin review with Gmail and WhatsApp because approval lead times can affect M4.

|Decision and accountable party|Needed before|Evidence to collect|Fallback while pending|
|---|---|---|---|
|Founder and integrations lead · Gmail|CRM-020 mailbox pilot|Approved project and callback domains, minimum read/send scopes, consent screen, verification and assessment disposition, test mailbox, retention and disconnect test|Manual communication logging from M2, show disconnected|
|Founder and integrations lead · WhatsApp|CRM-021 pilot|Official Business Platform or BSP approval, customer-owned test number, account binding, templates, consent, regional cost limits, webhook and delivery evidence|Disable connection and send, no unofficial route|
|Founder and privacy reviewer · AI|CRM-016 real evaluation|Authorized vendor, model, region, processing and retention terms, test budget ceiling, opt-out and deletion tests, approved evaluation corpus|AI off, deterministic tests labeled separately|
|Founder and finance · India and international checkout|CRM-026 sandbox then separate live approval|Eligibility, sandbox account, selected plan versions, rates, currencies, tax and invoice terms, refunds, failure states, webhook keys and reconciliation tests|Test catalog only, no checkout or charging|
|Founder and integrations lead · Microsoft and calendar|CRM-020 and 025|App registrations, scoped Graph grants, test mailbox and calendar, revocation, change reconciliation and booking conflict evidence|Manual activities and tasks|
|Owner of evidence · audit connector|CRM-011 remote ingestion|Authorized source and purpose, schema, content limits, provenance, retention and SSRF review|Authorized manual evidence only|
|Platform lead and founder · hosting and identity|Staging|Approved budget, region and accounts, environment isolation, managed identity with MFA for owners and operators, TLS, secret manager, private storage, logging, PITR, on-call and rollback drill|Local synthetic development only|
|Founder and legal reviewer · privacy|External onboarding|Jurisdiction review, terms, subprocessors, purpose and retention schedule, rights requests, breach escalation and approved communication policy|No customer data or commercial onboarding|
|Founder · validation and release|Beta and commercial launch|Pipeline walkthrough, observed pilot outcomes, margins, approved provider gaps and fallbacks, external security review, release revision and named target environment|Keep release blocked|

For each provider capture review date, named approver, environment, approved capability, scope, expiration, revocation route and protected evidence reference. Store credentials in the designated environment secret manager. Record separate results for deterministic tests, approved sandbox, staging and authorized live operation. A test credential or a successful contract test grants no live capability. Require an explicit beta fallback decision if Gmail or WhatsApp approval is missing. Do not waive isolation, consent or financial controls.
