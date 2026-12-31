const backendRoute = /^\/(?:v1(?:\/|$)|oauth2\/authorization\/keycloak$|login\/oauth2\/code\/keycloak$|logout$)/;

function unavailable(status) {
	return Response.json({ message: "Staging CRM backend unavailable." }, {
		status,
		headers: { "Cache-Control": "no-store" },
	});
}

export default {
	async fetch(request, env) {
		const url = new URL(request.url);
		if (/^\/actuator(?:\/|$)/.test(url.pathname)) return new Response(null, { status: 404 });
		if (!backendRoute.test(url.pathname)) return env.ASSETS.fetch(request);

		const origin = env.CRM_RENDER_ORIGIN;
		const token = env.CRM_EDGE_TOKEN;
		if (!/^https:\/\/[a-z0-9-]+\.onrender\.com$/.test(origin ?? "") ||
			!/^[0-9a-f]{64}$/.test(token ?? "")) return unavailable(503);

		const target = new URL(origin);
		target.pathname = url.pathname;
		target.search = url.search;
		const headers = new Headers(request.headers);
		for (const name of ["Host", "Forwarded", "X-Forwarded-Host", "X-Forwarded-Proto", "X-Forwarded-For"]) {
			headers.delete(name);
		}
		headers.set("X-CRM-Edge-Token", token);
		try {
			const upstream = await fetch(target, {
				method: request.method,
				headers,
				body: request.body,
				redirect: "manual",
			});
			const response = new Response(upstream.body, upstream);
			response.headers.set("Cache-Control", "private, no-store");
			return response;
		} catch {
			return unavailable(502);
		}
	},
};
