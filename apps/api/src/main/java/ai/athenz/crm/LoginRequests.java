package ai.athenz.crm;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

/** Keep a single trusted issuer and callback, even for brokered Google logins. */
final class LoginRequests implements OAuth2AuthorizationRequestResolver {
    private final DefaultOAuth2AuthorizationRequestResolver standard;
    private final DefaultOAuth2AuthorizationRequestResolver google;
    private final boolean enabled;

    LoginRequests(ClientRegistrationRepository clients, boolean enabled) {
        this.enabled = enabled;
        standard = new DefaultOAuth2AuthorizationRequestResolver(clients, "/oauth2/authorization");
        google = new DefaultOAuth2AuthorizationRequestResolver(clients, "/oauth2/authorization");
        google.setAuthorizationRequestCustomizer(builder -> {
            OAuth2AuthorizationRequestCustomizers.withPkce().accept(builder);
            builder.additionalParameters(params -> {
                params.put("kc_idp_hint", "google");
                // A stale Keycloak SSO session may still carry an unverified email.
                params.put("max_age", "0");
            });
        });
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        if (enabled && "GET".equals(request.getMethod())
                && "google".equals(request.getParameter("provider"))) {
            return google.resolve(request);
        }
        return standard.resolve(request);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String registrationId) {
        return standard.resolve(request, registrationId);
    }
}
