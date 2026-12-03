package com.pricing.backend.invitation;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.pricing.backend.generated.api.PricingPlansApi;
import com.pricing.invitation.InvitationAuthentication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.util.WebUtils;

@Configuration
class InvitationSecurity {

	@Bean
	InvitationAuthentication invitationAuthentication(JdbcClient jdbc) {
		return new InvitationAuthentication(jdbc);
	}

	@Bean
	SecurityFilterChain invitationChain(HttpSecurity http, InvitationAuthentication invitations)
			throws Exception {
		return http
				.securityMatcher(PathPatternRequestMatcher.withDefaults()
						.matcher(HttpMethod.GET, PricingPlansApi.PATH_LIST_PRICING_PLANS))
				.cors(Customizer.withDefaults())
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session
						.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.exceptionHandling(errors -> errors.authenticationEntryPoint(
						new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				.authorizeHttpRequests(requests -> requests.anyRequest()
						.access((authentication, context) -> {
							var cookie = WebUtils.getCookie(context.getRequest(),
									InvitationAuthentication.COOKIE_NAME);
							return new AuthorizationDecision(cookie != null
									&& invitations.findValidInvitation(cookie.getValue(),
											OffsetDateTime.now(ZoneOffset.UTC)).isPresent());
						}))
				.build();
	}
}
