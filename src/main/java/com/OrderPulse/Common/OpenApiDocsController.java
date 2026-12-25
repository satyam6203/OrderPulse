package com.OrderPulse.Common;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves OpenAPI 3.0.3 JSON at /v3/api-docs and an interactive Swagger UI page at /docs
 * without relying on third-party starter versions that may lag behind Spring Boot 4.x.
 */
@RestController
public class OpenApiDocsController {

    private static final String OPENAPI_JSON = """
            {
              "openapi": "3.0.3",
              "info": {
                "title": "Tomato Live (OrderPulse) API",
                "version": "1.0.0",
                "description": "Order dispatch, high-frequency rider location tracking, live SSE ETA streaming, signed payment webhooks, and grounded AI support."
              },
              "paths": {
                "/api/auth/register": { "post": { "tags": ["Auth"], "summary": "Register user and issue JWT + refresh token", "responses": { "201": { "description": "Created" } } } },
                "/api/auth/login": { "post": { "tags": ["Auth"], "summary": "Login with email and password", "responses": { "200": { "description": "OK" } } } },
                "/api/auth/refresh": { "post": { "tags": ["Auth"], "summary": "Rotate refresh token (with reuse detection)", "responses": { "200": { "description": "OK" } } } },
                "/api/auth/logout": { "post": { "tags": ["Auth"], "summary": "Revoke refresh and access tokens", "responses": { "204": { "description": "No Content" } } } },
                "/api/auth/me": { "get": { "tags": ["Auth"], "summary": "Get authenticated user profile", "responses": { "200": { "description": "OK" } } } },
                "/api/users": { "get": { "tags": ["Users"], "summary": "List users", "responses": { "200": { "description": "OK" } } }, "post": { "tags": ["Users"], "summary": "Create user", "responses": { "201": { "description": "Created" } } } },
                "/api/restaurants": { "get": { "tags": ["Restaurants"], "summary": "List restaurants", "responses": { "200": { "description": "OK" } } }, "post": { "tags": ["Restaurants"], "summary": "Create restaurant", "responses": { "201": { "description": "Created" } } } },
                "/api/orders": {
                  "post": {
                    "tags": ["Orders"],
                    "summary": "Create order (idempotent via Idempotency-Key header)",
                    "parameters": [{ "name": "Idempotency-Key", "in": "header", "required": true, "schema": { "type": "string" } }],
                    "responses": { "201": { "description": "Created" }, "200": { "description": "Idempotent replay" } }
                  }
                },
                "/api/orders/{id}": { "get": { "tags": ["Orders"], "summary": "Get order JSON (includes id, status, total)", "responses": { "200": { "description": "OK" } } } },
                "/api/orders/{id}/status": { "post": { "tags": ["Orders"], "summary": "Transition order status via state machine", "responses": { "200": { "description": "OK" }, "409": { "description": "Illegal transition or payment required" } } } },
                "/api/orders/{id}/track": { "get": { "tags": ["Tracking"], "summary": "Subscribe to live SSE stream (status, rider location, ETA)", "responses": { "200": { "description": "text/event-stream" } } } },
                "/api/riders/{id}/location": { "post": { "tags": ["Riders"], "summary": "Ingest rider location ping (every 5s; silent 60s -> OFFLINE)", "responses": { "200": { "description": "OK" } } } },
                "/api/riders/{id}/offers": { "get": { "tags": ["Dispatch"], "summary": "Get active pending dispatch offers for rider", "responses": { "200": { "description": "OK" } } } },
                "/api/riders/{id}/offers/{offerId}/accept": { "post": { "tags": ["Dispatch"], "summary": "Atomically accept dispatch offer (race-safe, 30s TTL, supports route batching)", "responses": { "200": { "description": "Accepted" }, "409": { "description": "Expired, already assigned, or at capacity" } } } },
                "/api/dispatch/surge": { "get": { "tags": ["Dispatch"], "summary": "Current surge multiplier, waiting orders, and effective dispatch radius/timeout", "responses": { "200": { "description": "OK" } } } },
                "/api/payments/webhook": {
                  "post": {
                    "tags": ["Payments"],
                    "summary": "Signed payment webhook (X-Signature: t=...,v1=...)",
                    "parameters": [{ "name": "X-Signature", "in": "header", "required": true, "schema": { "type": "string" } }],
                    "responses": { "200": { "description": "Processed or duplicate" }, "401": { "description": "Invalid or replayed signature" } }
                  }
                },
                "/api/support/ask": { "post": { "tags": ["AI Support"], "summary": "Grounded Spring AI customer delivery assistant with tool calling", "responses": { "200": { "description": "OK" }, "403": { "description": "Forbidden" } } } },
                "/api/support/history": { "get": { "tags": ["AI Support"], "summary": "Authenticated customer's support conversation history", "responses": { "200": { "description": "OK" } } } },
                "/api/admin/ai/ask": { "post": { "tags": ["AI Admin"], "summary": "ADMIN operations intelligence Q&A grounded in aggregated metrics", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/admin/ai/delays": { "get": { "tags": ["AI Admin"], "summary": "ADMIN list of classified delivery delays", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/admin/ai/insights": { "get": { "tags": ["AI Admin"], "summary": "ADMIN aggregated delivery delay and demand insights", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/admin/ai/analyze/{orderId}": { "post": { "tags": ["AI Admin"], "summary": "ADMIN trigger idempotent delay classification for an order", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/eval/actors": { "post": { "tags": ["Eval"], "summary": "Seed riders, restaurants, and customers (requires EVAL_ENABLED=true)", "responses": { "200": { "description": "OK" } } } }
              },
              "components": {
                "securitySchemes": {
                  "bearerAuth": { "type": "http", "scheme": "bearer", "bearerFormat": "JWT" }
                }
              },
              "security": [{ "bearerAuth": [] }]
            }
            """;

    private static final String DOCS_HTML = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <title>Tomato Live API Docs</title>
              <link rel="stylesheet" href="https://unpkg.com/swagger-ui-dist@5/swagger-ui.css" />
            </head>
            <body>
              <div id="swagger-ui"></div>
              <script src="https://unpkg.com/swagger-ui-dist@5/swagger-ui-bundle.js"></script>
              <script>
                window.ui = SwaggerUIBundle({ url: '/v3/api-docs', dom_id: '#swagger-ui' });
              </script>
            </body>
            </html>
            """;

    @GetMapping(value = "/v3/api-docs", produces = MediaType.APPLICATION_JSON_VALUE)
    public String openApiJson() {
        return OPENAPI_JSON;
    }

    @GetMapping(value = "/docs", produces = MediaType.TEXT_HTML_VALUE)
    public String swaggerUi() {
        return DOCS_HTML;
    }
}
