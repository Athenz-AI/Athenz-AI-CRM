package ai.athenz.crm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class Security {
    @Bean
    SecurityFilterChain chain(HttpSecurity http, @Value("${APP_ORIGIN}") String origin,
            ClientRegistrationRepository clients,
            @Value("${CRM_GOOGLE_LOGIN:false}") boolean googleLogin,
            @Value("${management.server.port:0}") int managementPort) throws Exception {
        var csrf = new org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository();
        return http.authorizeHttpRequests(a -> a
                .requestMatchers(req -> managementPort > 0 && req.getLocalPort() == managementPort
                        && "/actuator/prometheus".equals(req.getRequestURI())).permitAll()
                .requestMatchers("/actuator/health","/actuator/health/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/", "/index.html", "/assets/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.HEAD, "/", "/index.html", "/assets/**").permitAll()
                .requestMatchers("/v1/**").authenticated()
                .anyRequest().denyAll())
            .headers(h -> h.addHeaderWriter((req,res) -> {
                if (googleLogin && "/v1/session".equals(req.getRequestURI())
                        && (res.getStatus() == 401 || res.getStatus() == 403)) {
                    res.setHeader("X-CRM-Google-Login", "enabled");
                }
            }))
            .requestCache(c -> c.disable())
            .csrf(c -> c.csrfTokenRepository(csrf))
            .oauth2Login(o -> o
                .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(
                        new LoginRequests(clients, googleLogin)))
                .successHandler((req,res,auth) -> {
                    // Install before redirect so concurrent initial GETs share one token.
                    csrf.saveToken(csrf.generateToken(req),req,res);
                    res.sendRedirect(origin + "/");
                })
                .failureHandler((req,res,e) -> HttpBoundary.error(req,res,401)))
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req,res,ex) -> HttpBoundary.error(req,res,401))
                .accessDeniedHandler((req,res,ex) -> HttpBoundary.error(req,res,403)))
            .logout(l -> l.logoutSuccessHandler((req,res,a) -> res.setStatus(204)))
            .build();
    }
}
