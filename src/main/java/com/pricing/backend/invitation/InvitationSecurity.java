package com.pricing.backend.invitation;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.pricing.backend.generated.api.InvitationsApi;
import com.pricing.backend.generated.model.ErrorResponse;
import com.pricing.invitation.InvitationAuthentication;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.util.WebUtils;
import tools.jackson.databind.ObjectMapper;

@Configuration
class InvitationSecurity {

	@Bean
	InvitationAuthentication invitationAuthentication(JdbcClient jdbc) {
		return new InvitationAuthentication(jdbc);
	}

	@Bean
	SecurityFilterChain invitationChain(HttpSecurity http, InvitationAuthentication invitations,
			ObjectMapper json) throws Exception {
		var paths = PathPatternRequestMatcher.withDefaults();
		return http
				.cors(Customizer.withDefaults())
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session
						.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, ex) -> {
					response.setStatus(HttpStatus.UNAUTHORIZED.value());
					response.setContentType(MediaType.APPLICATION_JSON_VALUE);
					json.writeValue(response.getOutputStream(), new ErrorResponse("Unauthorized"));
				}))
				.authorizeHttpRequests(requests -> requests
						.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
						.requestMatchers(paths.matcher(HttpMethod.POST, InvitationsApi.PATH_ENTER_INVITATION))
						.permitAll()
						.requestMatchers(paths.matcher(HttpMethod.GET, "/actuator/health"),
								paths.matcher(HttpMethod.HEAD, "/actuator/health")).permitAll()
						.requestMatchers(paths.matcher(HttpMethod.GET, "/docs"),
								paths.matcher(HttpMethod.GET, "/swagger-ui/**"),
								paths.matcher(HttpMethod.GET, "/openapi.yaml"),
								paths.matcher(HttpMethod.GET, "/v3/api-docs"),
								paths.matcher(HttpMethod.GET, "/v3/api-docs.yaml"),
								paths.matcher(HttpMethod.GET, "/v3/api-docs/swagger-config")).permitAll()
						.anyRequest().access((authentication, context) -> {
							var cookie = WebUtils.getCookie(context.getRequest(),
									InvitationAuthentication.COOKIE_NAME);
							return new AuthorizationDecision(cookie != null
									&& invitations.findValidInvitation(cookie.getValue(),
											OffsetDateTime.now(ZoneOffset.UTC)).isPresent());
						}))
				.build();
	}
}
