import { expect, it } from "vitest";
import { exclude, preview, todayIn } from "./followUp";
import { money } from "./Home";

const candidate = {
	email: "client@example.test",
	permissionBasis: "CONSENT_RECORDED" as const,
	ownerId: "owner",
	possibleDuplicate: false,
	merged: false,
	converted: false,
	archivedAt: null,
	optedOut: false,
};
it("excludes restricted leads before preparing previews", () => {
	expect(exclude(candidate)).toBeNull();
	for (const change of [
		{ permissionBasis: "DO_NOT_CONTACT" as const },
		{ permissionBasis: "UNKNOWN" as const },
		{ permissionBasis: "OTHER_BASIS_RECORDED" as const },
		{ ownerId: null },
		{ optedOut: true },
		{ converted: true },
		{ merged: true },
		{ archivedAt: "2026-02-01" },
		{ possibleDuplicate: true },
		{ email: "" },
		{ email: "bad address" },
	])
		expect(exclude({ ...candidate, ...change })).toBeTruthy();
});
it("uses the workspace date on both sides of midnight", () => {
	const instant = new Date("2026-12-31T19:00:00Z");
	expect(todayIn("Asia/Kolkata", instant)).toBe("2027-01-01");
	expect(todayIn("America/New_York", instant)).toBe("2026-12-31");
});
it("uses only known templates on or after the scheduled day", () => {
	const draft = (date: string, service = "CRM") =>
		preview("Sam", service, date, "2026-12-31");
	expect(draft("")).toBeNull();
	expect(draft("2027-01-01")).toBeNull();
	expect(draft("2026-12-31")?.body).toContain("sales process");
	expect(draft("2026-12-29", "custom")?.subject).not.toContain("custom");
});
it("keeps every digit of large amounts", () => {
	expect(money("9007199254740993.5").replaceAll(/[^\d.]/g, "")).toBe(
		"9007199254740993.50",
	);
	expect(money("0.2")).toBe("0.20");
});
