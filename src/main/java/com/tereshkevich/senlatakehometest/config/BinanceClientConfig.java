package com.tereshkevich.senlatakehometest.config;

import com.tereshkevich.senlatakehometest.client.BinanceRateLimitInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

@Configuration(proxyBeanMethods = false)
public class BinanceClientConfig {

    @Bean
    public RestClient binanceRestClient(BinanceProperties properties,
                                        BinanceRateLimitInterceptor rateLimitInterceptor) {
        BinanceProperties.Client client = properties.client();

        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(client.connectTimeout())
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(client.readTimeout());

        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(rateLimitInterceptor)
                .build();
    }

}
