import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Layers } from "lucide-react";
import { api, type Field, type Session, type Workspace } from "./api";

type Draft = Omit<Field, "id" | "version">;
function field(
	name: string,
	type: Draft["type"],
	options: string[] = [],
): Draft {
	return { name, type, options, required: false };
}
export const brief = [
	field("Project type", "CHOICE", [
		"Product",
		"Website",
		"CRM",
		"IoT",
		"Other",
	]),
	field("Project brief", "TEXT"),
	field("Budget with currency", "TEXT"),
	field("Target launch", "DATE"),
];
const templates = {
	leads: [...brief, field("Next follow-up", "DATE")],
	deals: [
		...brief,
		field("Delivery phase", "CHOICE", [
			"Kickoff",
			"Discovery",
			"Design",
			"Development",
			"Testing",
			"Handover",
			"Support",
			"Complete",
		]),
		field("Next milestone", "TEXT"),
		field("Milestone date", "DATE"),
	],
};
export function matches(actual: Field, expected: Draft) {
	return (
		actual.name === expected.name &&
		actual.type === expected.type &&
		expected.options.every((value) => actual.options.includes(value))
	);
}

export function StudioSetup({
	workspace,
	session,
}: {
	workspace: Workspace;
	session: Session;
}) {
	const client = useQueryClient();
	const setup = useMutation({
		mutationFn: async () => {
			const plan: { kind: keyof typeof templates; draft: Draft }[] = [];
			for (const kind of ["leads", "deals"] as const) {
				const fields = await api.fields(
					workspace.id,
					kind,
					new AbortController().signal,
				);
				const missing = templates[kind].filter((draft) => {
					const found = fields.find(
						(f) => f.name.toLowerCase() === draft.name.toLowerCase(),
					);
					if (found && !matches(found, draft))
						throw new Error(
							`Review “${found.name}” in ${kind}. Its name, type or choices conflict with the Studio template.`,
						);
					return !found;
				});
				if (fields.length + missing.length > 20)
					throw new Error(
						`There isn’t enough room for ${missing.length} more fields in ${kind}.`,
					);
				for (const draft of missing) plan.push({ kind, draft });
			}
			for (const { kind, draft } of plan)
				await api.createField(
					workspace.id,
					kind,
					draft,
					crypto.randomUUID(),
					session.csrf,
				);
			return plan.length;
		},
		onSettled: () =>
			client.invalidateQueries({
				queryKey: ["fields", workspace.id, session.email],
			}),
	});
	return (
		<details className="studio-setup">
			<summary>
				<Layers size={17} /> ATHENZ Studio project fields
			</summary>
			<p>
				Capture the brief, budget and launch date for products, websites, CRM
				systems and IoT builds. Track the next follow-up on leads and delivery
				milestones on deals.
			</p>
			<p>
				Add up to five lead fields and seven deal fields in this workspace. All
				new fields are optional. Existing fields stay unchanged.
			</p>
			<button
				type="button"
				className="primary"
				disabled={setup.isPending}
				onClick={() => setup.mutate()}
			>
				{setup.isPending ? "Setting up…" : "Set up Studio fields"}
			</button>
			{setup.isError && (
				<p role="alert">
					{setup.error.message} Retry to add any remaining fields.
				</p>
			)}
			{setup.isSuccess && (
				<p role="status">
					{setup.data
						? "Studio fields ready."
						: "Studio fields already configured."}
				</p>
			)}
		</details>
	);
}
