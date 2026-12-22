package com.tereshkevich.senlatakehometest.config;

import java.net.http.HttpClient;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

import com.tereshkevich.senlatakehometest.client.BinanceApiClient;

@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "binance", types = BinanceApiClient.class)
public class BinanceClientConfig {

    @Bean
    public RestClientHttpServiceGroupConfigurer binanceHttpServiceGroupConfigurer(BinanceProperties properties) {
        return groups -> groups.filterByName("binance")
                .forEachClient((group, builder) -> configureRestClient(builder, properties));
    }

    /**
     * Applies shared Binance HTTP settings (timeouts, HTTP/1.1, base URL) to a {@link RestClient.Builder}.
     */
    public static RestClient.Builder configureRestClient(RestClient.Builder builder, BinanceProperties properties) {
        BinanceProperties.Client client = properties.client();

        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(client.connectTimeout())
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(client.readTimeout());

        return builder
                .baseUrl(normalizeBaseUrl(properties.baseUrl()))
                .requestFactory(requestFactory);
    }

    /**
     * Builds a standalone {@link RestClient} with the same settings as the HTTP interface group.
     * Intended for tests that exercise client behaviour without a Spring context.
     */
    public static RestClient buildRestClient(BinanceProperties properties) {
        return configureRestClient(RestClient.builder(), properties).build();
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null) {
            return "";
        }
        return StringUtils.trimTrailingCharacter(baseUrl.trim(), '/');
    }
}
