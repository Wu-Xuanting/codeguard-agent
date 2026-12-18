package com.codeguard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class GithubClientConfig {

    @Bean
    public RestClient githubRestClient(CodeguardProperties properties) {
        CodeguardProperties.GithubProperties github = properties.github();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) github.connectTimeout().toMillis());
        requestFactory.setReadTimeout((int) github.readTimeout().toMillis());

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(github.apiBaseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader(HttpHeaders.USER_AGENT, "codeguard-agent")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28");

        if (github.token() != null && !github.token().isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + github.token().trim());
        }

        return builder.build();
    }
}
