import { z } from "zod";
import type { Lead } from "./api";

const questions = new Map([
	[
		"Website",
		"Which pages matter most for launch, and do you already have content for them?",
	],
	["CRM", "Which part of your sales process takes the most manual work today?"],
	[
		"IoT",
		"Which devices will we need to connect, and what connectivity is available on site?",
	],
	["Product", "What should a user be able to accomplish in the first version?"],
	["Other", "What would you like the first milestone to deliver?"],
]);

type Candidate = Pick<
	Lead,
	| "email"
	| "archivedAt"
	| "merged"
	| "converted"
	| "permissionBasis"
	| "possibleDuplicate"
	| "ownerId"
	| "optedOut"
>;
export function exclude(lead: Candidate) {
	if (lead.archivedAt || lead.merged || lead.converted)
		return "Inactive or converted";
	if (lead.optedOut) return "Opted out";
	if (lead.permissionBasis === "DO_NOT_CONTACT") return "Do not contact";
	if (lead.permissionBasis !== "CONSENT_RECORDED") return "No recorded consent";
	if (!lead.ownerId) return "Unassigned";
	if (!z.email().safeParse(lead.email).success)
		return "Missing or invalid email";
	if (lead.possibleDuplicate) return "Review duplicate";
	return null;
}

/** The current date where the workspace operates, whatever the browser's zone. */
export function todayIn(timeZone: string, now = new Date()) {
	const parts = new Intl.DateTimeFormat("en", {
		timeZone,
		year: "numeric",
		month: "2-digit",
		day: "2-digit",
	}).formatToParts(now);
	const part = (type: string) => parts.find((p) => p.type === type)?.value;
	return `${part("year")}-${part("month")}-${part("day")}`;
}

export function preview(
	name: string,
	project: string,
	due: string,
	today: string,
) {
	if (!due || due > today) return null;
	const service = questions.has(project) ? project : "Other";
	const topic =
		service === "Other"
			? "project"
			: service === "IoT" || service === "CRM"
				? `${service} project`
				: service.toLowerCase();
	return {
		subject: `Your ${topic} enquiry with ATHENZ Studio`,
		body: `Hi ${name.trim()},\n\nI’m following up on your ${topic} enquiry. ${questions.get(service)}\n\nA short reply is enough for us to suggest the next step. If you’d prefer no further follow-ups, please let us know.\n\nATHENZ Studio`,
	};
}
