import { readFileSync } from "node:fs";
import { expect, it } from "vitest";
import { z } from "zod";
import { wireSchemas } from "./api";

type Shape = {
	type?: string;
	properties?: Record<string, Shape>;
	required?: string[];
	enum?: string[];
	items?: Shape;
	anyOf?: Shape[];
	$ref?: string;
	format?: string;
};
const spec = JSON.parse(
	readFileSync("../../packages/api-contract/openapi.json", "utf8"),
);
const schemas: Record<string, Shape> = spec.components.schemas;

// Compare response structure without duplicating server-side validation rules.
function structural(schema: Shape): unknown {
	if (schema.$ref) {
		const target = schemas[schema.$ref.split("/").pop() ?? ""];
		if (!target) throw Error("Unresolved schema reference");
		return structural(target);
	}
	return {
		type: schema.type,
		format: schema.format === "uuid" ? "uuid" : undefined,
		required: schema.required?.toSorted(),
		alternatives: schema.enum?.toSorted(),
		properties:
			schema.properties &&
			Object.fromEntries(
				Object.entries(schema.properties).map(([key, value]) => [
					key,
					structural(value),
				]),
			),
		items: schema.items && structural(schema.items),
		anyOf: schema.anyOf?.map(structural),
	};
}

for (const [name, validator] of Object.entries(wireSchemas)) {
	it(`matches ${name} response shape and enums to OpenAPI`, () => {
		const schema = schemas[name];
		if (!schema) throw Error("Missing response contract");
		const client = z.toJSONSchema(validator, { reused: "inline" });
		expect(structural(client as Shape)).toEqual(structural(schema));
	});
}
