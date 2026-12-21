package com.syncdoc.backend.config;

import com.syncdoc.backend.websocket.JwtHandshakeInterceptor;
import com.syncdoc.backend.websocket.SyncWebSocketHandler;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final SyncWebSocketHandler syncWebSocketHandler;
    private final JwtHandshakeInterceptor jwtHandshakeInterceptor;
    private final List<String> allowedOrigins;

    public WebSocketConfig(
            SyncWebSocketHandler syncWebSocketHandler,
            JwtHandshakeInterceptor jwtHandshakeInterceptor) {
        this.syncWebSocketHandler = syncWebSocketHandler;
        this.jwtHandshakeInterceptor = jwtHandshakeInterceptor;
        this.allowedOrigins = List.of(
                "http://localhost:5173",
                "http://127.0.0.1:5173",
                "http://100.107.61.66:5173",
                "http://100.107.61.66:8080");

    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(syncWebSocketHandler, "/ws/sync/{docId}")
                .addInterceptors(jwtHandshakeInterceptor)
                .setAllowedOrigins(allowedOrigins.toArray(String[]::new));
    }
}
