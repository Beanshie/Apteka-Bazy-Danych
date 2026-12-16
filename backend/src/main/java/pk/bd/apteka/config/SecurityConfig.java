package pk.bd.apteka.config;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import pk.bd.apteka.security.AccountRefreshFilter;
import pk.bd.apteka.security.PublicEndpoints;
import pk.bd.apteka.service.AuthService;

@Configuration
@SecurityScheme(name = "sessionCookie", type = SecuritySchemeType.APIKEY,
    in = SecuritySchemeIn.COOKIE, paramName = "JSESSIONID")
public class SecurityConfig {
  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  SecurityContextRepository securityContextRepository() {
    var sessions = new HttpSessionSecurityContextRepository();
    sessions.setDisableUrlRewriting(true);
    return new DelegatingSecurityContextRepository(
        new RequestAttributeSecurityContextRepository(), sessions);
  }

  @Bean
  CsrfTokenRepository csrfTokenRepository() {
    return new HttpSessionCsrfTokenRepository();
  }

  @Bean
  SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrf) {
    return new CompositeSessionAuthenticationStrategy(List.of(
        new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrf)));
  }

  @Bean
  LogoutHandler sessionLogoutHandler(SecurityContextRepository contexts, CsrfTokenRepository csrf,
      @Value("${server.servlet.session.cookie.name}") String name,
      @Value("${server.servlet.session.cookie.path}") String path,
      @Value("${server.servlet.session.cookie.secure}") boolean secure) {
    var contextLogout = new SecurityContextLogoutHandler();
    contextLogout.setSecurityContextRepository(contexts);
    var cookie = new Cookie(name, "");
    cookie.setPath(path);
    cookie.setMaxAge(0);
    cookie.setHttpOnly(true);
    cookie.setSecure(secure);
    cookie.setAttribute("SameSite", "Lax");
    return new CompositeLogoutHandler(new CsrfLogoutHandler(csrf), contextLogout,
        new CookieClearingLogoutHandler(cookie));
  }

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository contexts,
      CsrfTokenRepository csrf, AuthService accounts, LogoutHandler sessionLogoutHandler) throws Exception {
    var maskedTokens = new XorCsrfTokenRequestAttributeHandler();
    var headerOnly = new CsrfTokenRequestHandler() {
      @Override
      public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
        maskedTokens.handle(request, response, token);
      }

      @Override
      public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
        return request.getHeader(token.getHeaderName()) == null
            ? null : maskedTokens.resolveCsrfTokenValue(request, token);
      }
    };
    return http
        .cors(cors -> {})
        .csrf(config -> config.csrfTokenRepository(csrf).csrfTokenRequestHandler(headerOnly))
        .securityContext(config -> config.securityContextRepository(contexts))
        .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        .requestCache(config -> config.requestCache(new NullRequestCache()))
        .authorizeHttpRequests(config -> config
            .requestMatchers(PublicEndpoints::matches).permitAll()
            .requestMatchers(HttpMethod.GET, "/auth/me").authenticated()
            .requestMatchers("/pracownicy", "/pracownicy/**").hasRole("ADMIN")
            .requestMatchers(HttpMethod.GET, "/dostawcy", "/dostawcy/*")
                .hasAnyRole("FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers("/produkty", "/produkty/*", "/kategorie", "/kategorie/*", "/dostawcy", "/dostawcy/*")
                .hasAnyRole("KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.GET, "/platnosci", "/platnosci/*")
                .hasAnyRole("KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.POST, "/platnosci")
                .hasAnyRole("KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.POST, "/platnosci/*/symuluj-oplacenie").hasRole("KLIENT")
            .requestMatchers("/platnosci", "/platnosci/*").hasAnyRole("FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.GET, "/raporty/ranking-klientow", "/raporty/sprzedaz-wg-kategorii",
                "/raporty/produkty-drozsze-od-sredniej", "/raporty/niezamawiane-produkty")
                .hasAnyRole("KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.GET, "/raporty/katalog-produktow", "/raporty/zamowienia-rx",
                "/raporty/podsumowanie-zamowien").hasAnyRole("FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.GET, "/zamowienia/*/wartosc")
                .hasAnyRole("KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.POST, "/zamowienia/zloz").hasAnyRole("KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN")
            .requestMatchers(HttpMethod.POST, "/zamowienia/archiwizuj").hasRole("ADMIN")
            .requestMatchers("/zamowienia/zloz", "/zamowienia/archiwizuj").denyAll()
            .requestMatchers("/klienci", "/klienci/*", "/adresy", "/adresy/*", "/recepty", "/recepty/*",
                "/zamowienia", "/zamowienia/*", "/zamowienia/*/pozycje", "/zamowienia/*/pozycje/*")
                .hasAnyRole("KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN")
            .anyRequest().denyAll())
        .addFilterBefore(new AccountRefreshFilter(accounts, contexts, sessionLogoutHandler), AuthorizationFilter.class)
        .exceptionHandling(config -> config
            .authenticationEntryPoint((request, response, error) -> response.setStatus(401))
            .accessDeniedHandler((request, response, error) -> response.setStatus(403)))
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .build();
  }
}
