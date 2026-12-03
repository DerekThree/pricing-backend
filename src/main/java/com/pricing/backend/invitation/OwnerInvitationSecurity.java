package com.pricing.backend.invitation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.pricing.backend.generated.api.InvitationsApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

@Configuration
@ImportAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
class OwnerInvitationSecurity {

	@Bean
	@Order(1)
	SecurityFilterChain ownerInvitationChain(HttpSecurity http,
			@Value("${INVITATION_KEY:}") String key) throws Exception {
		byte[] expected = key.getBytes(StandardCharsets.UTF_8);
		var paths = PathPatternRequestMatcher.withDefaults();
		return http
				.securityMatcher(new OrRequestMatcher(
						paths.matcher(HttpMethod.POST, InvitationsApi.PATH_CREATE_INVITATION),
						paths.matcher(HttpMethod.POST, InvitationsApi.PATH_LIST_INVITATIONS),
						paths.matcher(HttpMethod.POST, InvitationsApi.PATH_DELETE_INVITATION)))
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session
						.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.exceptionHandling(errors -> errors.authenticationEntryPoint(
						new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				.authorizeHttpRequests(requests -> requests.anyRequest()
						.access((authentication, context) -> {
							String header = context.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
							return new AuthorizationDecision(!key.isBlank()
									&& matchesBearer(header, expected));
						}))
				.build();
	}

	private static boolean matchesBearer(String header, byte[] expected) {
		return header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)
				&& MessageDigest.isEqual(expected, header.substring(7).getBytes(StandardCharsets.UTF_8));
	}
}
