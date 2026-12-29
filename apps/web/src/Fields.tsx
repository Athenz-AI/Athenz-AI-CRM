import { useMutation, useQuery } from "@tanstack/react-query";
import {
	createContext,
	type ReactNode,
	useContext,
	useId,
	useRef,
	useState,
} from "react";
import {
	type AccessKind,
	api,
	type CustomerKind,
	type Field,
	type FieldValue,
	type Session,
	type Workspace,
} from "./api";
import { RecordError } from "./RecordControls";
import { brief, matches, StudioSetup } from "./Studio";

type Scope = { workspace: Workspace; session: Session; kind: AccessKind };
const Context = createContext<
	(Scope & { definitions: Field[]; refetch: () => Promise<unknown> }) | null
>(null);
export function useScope() {
	const value = useContext(Context);
	if (!value) throw new Error("Record fields require a workspace");
	return value;
}

export function RecordFields({
	children,
	...scope
}: Scope & { children: ReactNode }) {
	const { workspace, session, kind } = scope;
	const definitions = useQuery({
		queryKey: ["fields", workspace.id, session.email, kind],
		queryFn: ({ signal }) => api.fields(workspace.id, kind, signal),
		refetchOnWindowFocus: false,
		refetchOnReconnect: false,
	});
	if (definitions.isPending) return <p role="status">Loading fields…</p>;
	if (definitions.isError)
		return (
			<>
				<RecordError error={definitions.error} />
				<button type="button" onClick={() => definitions.refetch()}>
					Reload fields
				</button>
			</>
		);
	return (
		<Context.Provider
			value={{
				...scope,
				definitions: definitions.data,
				refetch: definitions.refetch,
			}}
		>
			{children}
		</Context.Provider>
	);
}

export function FieldSettings() {
	const { workspace, session, kind, definitions, refetch } = useScope();
	const [editing, setEditing] = useState<Field | "new">();
	const [open, setOpen] = useState(false);
	if (workspace.role !== "ADMIN" && workspace.role !== "OWNER") return null;
	return (
		<div className="field-settings">
			<button
				type="button"
				className="secondary"
				aria-expanded={open}
				onClick={() => {
					setOpen(!open);
					setEditing(undefined);
				}}
			>
				Manage custom fields
			</button>
			{open && (
				<section aria-label="Custom fields" className="panel lead-form">
					<h2>Custom fields for {kind}</h2>
					{editing ? (
						<DefinitionForm
							field={editing === "new" ? undefined : editing}
							close={() => setEditing(undefined)}
							saved={async () => {
								await refetch();
								setEditing(undefined);
							}}
						/>
					) : (
						<>
							{(kind === "leads" || kind === "deals") && (
								<StudioSetup workspace={workspace} session={session} />
							)}
							{definitions.map((field) => (
								<div key={field.id} className="row">
									<strong>
										{field.name}
										{field.required ? " (required)" : ""}
									</strong>
									<button
										type="button"
										aria-label={`Edit field ${field.name}`}
										onClick={() => setEditing(field)}
									>
										Edit field
									</button>
								</div>
							))}
							{definitions.length < 20 ? (
								<button type="button" onClick={() => setEditing("new")}>
									New field
								</button>
							) : (
								<p>20 fields in use.</p>
							)}
						</>
					)}
				</section>
			)}
		</div>
	);
}

const labels: Record<Field["type"], string> = {
	TEXT: "Text",
	NUMBER: "Number",
	DATE: "Date",
	BOOLEAN: "Yes or no",
	CHOICE: "Choice",
};
function DefinitionForm({
	field,
	saved,
	close,
}: {
	field?: Field;
	saved: () => Promise<void>;
	close: () => void;
}) {
	const { workspace, session, kind } = useScope();
	const [type, setType] = useState<Field["type"]>(field?.type ?? "TEXT");
	const retry = useRef<{ payload: string; key: string } | null>(null);
	const save = useMutation({
		mutationFn: (form: FormData) => {
			const draft = {
				name: String(form.get("name")).trim(),
				type,
				required: form.has("required"),
				options:
					type === "CHOICE"
						? String(form.get("options"))
								.split("\n")
								.map((value) => value.trim())
								.filter(Boolean)
						: [],
			};
			if (field)
				return api.editField(
					workspace.id,
					kind,
					field.id,
					{ ...draft, version: field.version },
					session.csrf,
				);
			const payload = JSON.stringify(draft);
			if (retry.current?.payload !== payload)
				retry.current = { payload, key: crypto.randomUUID() };
			return api.createField(
				workspace.id,
				kind,
				draft,
				retry.current.key,
				session.csrf,
			);
		},
		onSuccess: saved,
	});
	return (
		<form
			onSubmit={(event) => {
				event.preventDefault();
				save.mutate(new FormData(event.currentTarget));
			}}
		>
			<fieldset disabled={save.isPending}>
				<label>
					Field name
					<input
						name="name"
						maxLength={80}
						required
						defaultValue={field?.name}
					/>
				</label>
				<label>
					Field type
					<select
						value={type}
						disabled={!!field}
						onChange={(event) => setType(event.target.value as Field["type"])}
					>
						{Object.entries(labels).map(([value, label]) => (
							<option key={value} value={value}>
								{label}
							</option>
						))}
					</select>
				</label>
				{type === "CHOICE" && (
					<label>
						Options (one per line, up to 30)
						<textarea
							name="options"
							required
							defaultValue={field?.options.join("\n")}
						/>
					</label>
				)}
				<label className="record-checkbox">
					<input
						type="checkbox"
						name="required"
						defaultChecked={field?.required}
					/>
					Required for new records and edits
				</label>
				<div className="record-actions">
					<button type="submit" className="primary">
						Save field
					</button>
					<button type="button" onClick={close}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={save.error} />
		</form>
	);
}

function useValues(record?: { id: string; version: number }) {
	const { kind, workspace, session, definitions } = useScope();
	return useQuery({
		queryKey: [
			"field-values",
			workspace.id,
			session.email,
			kind,
			record?.id,
			record?.version,
			definitions.map((f) => [f.id, f.version]),
		],
		queryFn: ({ signal }) =>
			api.fieldValues(workspace.id, kind, record?.id ?? "", signal),
		enabled: !!record && definitions.length > 0,
		refetchOnWindowFocus: false,
		refetchOnReconnect: false,
		gcTime: 0,
	});
}
export function FieldDetails({
	record,
}: {
	record: { id: string; version: number };
}) {
	const { definitions } = useScope();
	const [open, setOpen] = useState(false);
	const values = useValues(open ? record : undefined);
	if (!definitions.length) return null;
	return (
		<details
			className="lead-source"
			onToggle={(event) => setOpen(event.currentTarget.open)}
		>
			<summary>Custom fields</summary>
			{open && values.isPending && <p role="status">Loading values…</p>}
			<RecordError error={values.error} />
			{open && values.isSuccess && (
				<dl className="record-details">
					{definitions.map((field) => (
						<div key={field.id}>
							<dt>{field.name}</dt>
							<dd>
								{values.data.find((v) => v.fieldId === field.id)?.value ?? "—"}
							</dd>
						</div>
					))}
				</dl>
			)}
		</details>
	);
}

export function useFieldInputs(record?: { id: string; version: number }) {
	const { definitions } = useScope();
	const values = useValues(record);
	return fieldInputs(useId(), definitions, values, !!record);
}

export function useNewRecordFields(
	workspace: string,
	email: string,
	kind: CustomerKind | "deals",
	enabled: boolean,
	source?: { id: string; version: number },
) {
	const definitions = useQuery({
		queryKey: ["fields", workspace, email, kind],
		queryFn: ({ signal }) => api.fields(workspace, kind, signal),
		enabled,
		refetchOnWindowFocus: false,
		refetchOnReconnect: false,
	});
	const origin = useScope();
	const shared = brief.filter(
		(spec) =>
			origin.definitions.some((f) => matches(f, spec)) &&
			definitions.data?.some((f) => matches(f, spec)),
	);
	const copy =
		enabled &&
		kind === "deals" &&
		origin.kind === "leads" &&
		!!source &&
		shared.length > 0;
	const values = useValues(copy ? source : undefined);
	const defaults = new Map<string, string>();
	for (const spec of shared) {
		const from = origin.definitions.find((f) => matches(f, spec));
		const value = values.data?.find(
			(v) => v.fieldId === from?.id && v.version === from?.version,
		)?.value;
		if (value && (spec.type !== "CHOICE" || spec.options.includes(value)))
			defaults.set(spec.name, value);
	}
	const waiting = copy && !values.isSuccess;
	const inputs = fieldInputs(
		useId(),
		definitions.data ?? [],
		undefined,
		false,
		defaults,
	);
	return {
		...inputs,
		inputs: waiting ? null : inputs.inputs,
		error: definitions.error ?? (copy ? values.error : null),
		pending: waiting || (enabled && !definitions.isSuccess),
	};
}

function fieldInputs(
	prefix: string,
	definitions: Field[],
	values: ReturnType<typeof useValues> | undefined,
	existing: boolean,
	defaults?: Map<string, string>,
) {
	const outdated = values?.data?.some(
		(value) =>
			!definitions.some(
				(field) =>
					field.id === value.fieldId && field.version === value.version,
			),
	);
	const pending =
		existing && definitions.length > 0 && (!values?.isSuccess || !!outdated);
	const inputs = pending ? (
		outdated ? (
			<p role="alert">
				Field definitions changed. Refresh before editing this record.
			</p>
		) : values?.error ? (
			<RecordError error={values.error} />
		) : (
			<p role="status">Loading values…</p>
		)
	) : (
		definitions.map((field) => {
			const initial =
				values?.data?.find((v) => v.fieldId === field.id)?.value ??
				defaults?.get(field.name) ??
				"";
			const props = {
				id: `${prefix}-${field.id}`,
				name: `field-${field.id}`,
				required: field.required,
				defaultValue: initial,
			};
			return (
				<label key={`${field.id}-${field.version}`} htmlFor={props.id}>
					{field.name}
					{field.type === "CHOICE" || field.type === "BOOLEAN" ? (
						<select {...props}>
							<option value="">Choose…</option>
							{field.type === "BOOLEAN" ? (
								<>
									<option value="true">Yes</option>
									<option value="false">No</option>
								</>
							) : (
								field.options.map((value) => (
									<option key={value} value={value}>
										{value}
									</option>
								))
							)}
						</select>
					) : field.type === "DATE" ? (
						<input {...props} type="date" />
					) : field.type === "NUMBER" ? (
						<input
							{...props}
							inputMode="decimal"
							pattern="-?[0-9]{1,18}([.][0-9]{1,8})?"
							title="Up to 18 digits and 8 decimal places"
						/>
					) : (
						<input
							{...props}
							maxLength={500}
							placeholder={
								field.name === "Project brief"
									? "Client goal, deliverables and constraints"
									: field.name === "Budget with currency"
										? "e.g. 5,000 USD"
										: undefined
							}
						/>
					)}
				</label>
			);
		})
	);
	function extract(form: FormData) {
		if (!definitions.length) return undefined;
		const customFields: FieldValue[] = [];
		for (const field of definitions) {
			const key = `field-${field.id}`;
			const value = String(form.get(key) ?? "").trim();
			form.delete(key);
			if (value)
				customFields.push({ fieldId: field.id, version: field.version, value });
		}
		return customFields;
	}
	return { inputs, pending, extract };
}

export function ProjectSummary({
	record,
}: {
	record: { id: string; version: number };
}) {
	const { definitions } = useScope();
	const fields = definitions.filter((f) =>
		[
			"Project type",
			"Target launch",
			"Delivery phase",
			"Next milestone",
			"Milestone date",
		].includes(f.name),
	);
	const values = useValues(fields.length ? record : undefined);
	if (!fields.length) return null;
	if (values.isError) return <RecordError error={values.error} />;
	if (values.isPending) return <p role="status">Loading project…</p>;
	return (
		<dl>
			{fields.map((field) => (
				<div key={field.id}>
					<dt>{field.name}</dt>
					<dd>
						{values.data.find((v) => v.fieldId === field.id)?.value || "—"}
					</dd>
				</div>
			))}
		</dl>
	);
}
