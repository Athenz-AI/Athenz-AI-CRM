import type { Deal, Lead } from "./api";
import { exclude, preview } from "./followUp";

export type Mode =
	"Enquiry" | "Email" | "Voice" | "Proposal" | "Project manager" | "Handover";
export type Work = { status: string; body?: string };
export type Facts = Record<string, string>;
const services = new Map([
	[
		"Website",
		[
			"Which pages and conversion goals matter most?",
			"Sitemap, responsive page designs and a staging site",
			"Test forms, redirects, mobile layouts and domain routing",
			"Transfer hosting access and provide a content editing guide",
		],
	],
	[
		"Product",
		[
			"Who is the first user and which task should they complete?",
			"User journey, clickable prototype and a working core flow",
			"Run acceptance tests for the core user journey",
			"Deliver source, release notes and deployment instructions",
		],
	],
	[
		"CRM",
		[
			"Which teams, records and integrations are in scope?",
			"Process map, role matrix and sample data import",
			"Validate role access and reconcile a sample import",
			"Provide administrator training and an import and recovery guide",
		],
	],
	[
		"IoT",
		[
			"Which devices, protocols and site conditions must we support?",
			"Device inventory, bench prototype and telemetry dashboard",
			"Verify device readings, offline recovery and site connectivity",
			"Deliver device inventory, firmware versions and maintenance instructions",
		],
	],
	[
		"Other",
		[
			"What outcome should the first milestone demonstrate?",
			"Discovery notes and a milestone plan",
			"Review agreed acceptance criteria with the client",
			"Deliver agreed files and operating instructions",
		],
	],
]);
export function plan(
	mode: Mode,
	record: Lead | Deal,
	f: Facts,
	today: string,
): Work {
	const project = f["Project type"] ?? "";
	const service = services.has(project) ? project : "Other";
	const [ask = "", scope = "", test = "", transfer = ""] =
		services.get(service) ?? [];
	const brief =
			f["Project brief"] || ("title" in record ? record.details : undefined),
		budget = f["Budget with currency"],
		launch = f["Target launch"],
		due = f["Next follow-up"] ?? "";
	const missing = [
		"Project type",
		"Project brief",
		"Budget with currency",
		"Target launch",
	].filter((key) => (key === "Project brief" ? !brief : !f[key]));
	if (record.archivedAt) return { status: "Archived" };
	if ("email" in record) {
		if (record.merged || record.converted)
			return { status: "Inactive enquiry" };
		if (mode === "Enquiry") {
			if (record.possibleDuplicate)
				return { status: "Review possible duplicate first" };
			const gaps = [...missing];
			if (!record.ownerId) gaps.push("Lead owner");
			if (!record.phone && !record.email) gaps.push("Contact details");
			return {
				status: gaps.length
					? `${gaps.length} gaps to review`
					: "Ready for discovery",
				body: [
					[record.name, record.company].filter(Boolean).join(" · "),
					brief || "No brief recorded.",
					gaps.length
						? `Confirm ${gaps.join(", ").toLowerCase()}.`
						: "Review the brief with the client.",
					ask,
					record.optedOut || record.permissionBasis === "DO_NOT_CONTACT"
						? "Internal review only. Do not contact."
						: due
							? `Follow-up date · ${due}`
							: "Set a follow-up date after reviewing permission.",
				].join("\n\n"),
			};
		}
		if (mode === "Email") {
			const reason = exclude(record);
			if (reason) return { status: reason };
			const mail = preview(record.name, service, due, today);
			if (mail)
				return {
					status: "Unverified · preview only",
					body: `${mail.subject}\n\n${mail.body}`,
				};
		}
		if (mode === "Voice") {
			if (record.optedOut) return { status: "Opted out" };
			if (record.permissionBasis === "DO_NOT_CONTACT")
				return { status: "Do not contact" };
			if (
				record.permissionBasis !== "CONSENT_RECORDED" ||
				record.channel !== "PHONE"
			)
				return { status: "No recorded phone enquiry with consent" };
			if (
				!record.ownerId ||
				record.possibleDuplicate ||
				!/^\+[1-9]\d{6,14}$/.test(record.phone)
			)
				return { status: "Review owner, phone or duplicate" };
			if (due && due <= today)
				return {
					status: "Rehearsal only · call permission unverified",
					body: `Hello, I’m the automated assistant from ATHENZ Studio, following up on your enquiry. Is now a good time to talk?`,
				};
		}
		return { status: due ? `Scheduled for ${due}` : "No follow-up date" };
	}
	const clientRequirements = record.requirements
		? `Client requirements · ${record.requirements}`
		: "";
	const team = record.deliveryTeam
		? `Delivery team · ${record.deliveryTeam}`
		: "";
	if (mode === "Proposal" && record.outcome === "OPEN") {
		return {
			status: missing.length
				? "Scope needs confirmation"
				: "Ready for team review",
			body: [
				`${record.title} · Scope for discussion`,
				brief || "Client goal to confirm",
				clientRequirements,
				team,
				`Suggested deliverables\n${scope}.`,
				`Acceptance\n${test}.`,
				"Client budget · " +
					(budget || "To confirm") +
					"\nTarget launch · " +
					(launch || "To confirm"),
				"Confirm pricing, dependencies, exclusions and delivery dates before sharing.",
			]
				.filter(Boolean)
				.join("\n\n"),
		};
	}
	if (record.outcome !== "WON") return { status: "Requires a won deal" };
	const phase = f["Delivery phase"] || "Kickoff",
		next = f["Next milestone"],
		date = f["Milestone date"];
	if (mode === "Project manager") {
		if (phase === "Complete") return { status: "Complete" };
		const actions: Facts = {
			Kickoff: "Confirm stakeholders and arrange kickoff",
			Discovery: ask,
			Design: "Request design feedback and agree acceptance criteria",
			Development: "Review build progress and blockers",
			Testing: test,
			Handover: transfer,
			Support: "Review support issues and confirm the next check-in",
		};
		return {
			status: !date
				? "Set milestone date"
				: date < today
					? "Overdue"
					: date === today
						? "Due today"
						: "Upcoming",
			body: [
				`${record.title} · ${phase}`,
				team,
				next || "Define the next milestone",
				date || "Date pending",
				actions[phase] || "Review current progress",
				launch && date && date > launch
					? "Milestone falls after target launch. Review timing."
					: "",
			]
				.filter(Boolean)
				.join("\n\n"),
		};
	}
	if (mode === "Handover") {
		if (!["Testing", "Handover", "Support", "Complete"].includes(phase))
			return { status: "Waiting for testing" };
		return {
			status: `${phase} · acceptance checklist`,
			body: [
				record.title,
				clientRequirements,
				team,
				`□ ${test}`,
				`□ ${transfer}`,
				"□ Confirm ownership and transfer access securely",
				"□ Record client sign-off and any outstanding issues",
				"□ Agree support contact, coverage and review date",
			]
				.filter(Boolean)
				.join("\n\n"),
		};
	}
	return { status: "Not applicable" };
}
export const replies = {
	Available:
		"Thank you. What would you like us to cover in a discovery meeting, and which time and time zone work best? Our team will confirm availability.",
	"Call later": "What day, time and time zone would suit you for a callback?",
	"Speak to a person": "Of course. Would you like a team member to follow up?",
	"Stop calls": "Understood. I’ll end the call now. Thank you.",
};
