package com.OrderPulse.Common;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Serves OpenAPI 3.0.3 JSON at /v3/api-docs and an interactive Swagger UI page at /docs
 * with full request/response schemas and examples.
 */
@RestController
public class OpenApiDocsController {

    private static final String OPENAPI_JSON = """
            {
              "openapi": "3.0.3",
              "info": {
                "title": "OrderPulse API",
                "version": "1.0.0",
                "description": "Order dispatch, high-frequency rider location tracking, live SSE ETA streaming, signed payment webhooks, and grounded AI support. End-to-end order flow: (1) Seed or register actors via POST /api/eval/actors (or /api/auth/register). (2) Call GET /api/restaurants/{id}/menu to copy item.id as menuItemId. (3) Call POST /api/orders with Idempotency-Key header -> PLACED (returns id, status, total). (4) Send signed POST /api/payments/webhook (payment.succeeded with matching amount). (5) Restaurant calls POST /api/orders/{id}/status with ACCEPTED then READY. (6) Rider pings POST /api/riders/{id}/location (accepts {latitude,longitude} or {lat,lng}), polls GET /api/riders/{id}/offers, and calls POST /api/riders/{id}/offers/{offerId}/accept. (7) Customer streams live ETA via GET /api/orders/{id}/track (SSE). (8) Rider transitions status PICKED_UP -> DELIVERED."
              },
              "paths": {
                "/health": {
                  "get": {
                    "tags": ["Health"],
                    "summary": "Service health check",
                    "responses": {
                      "200": { "description": "Service and database are UP" },
                      "503": { "description": "Database check degraded" }
                    }
                  }
                },
                "/api/auth/register": {
                  "post": {
                    "tags": ["Auth"],
                    "summary": "Register user (CUSTOMER, RESTAURANT, RIDER) and issue JWT + refresh token",
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/RegisterRequest" },
                          "example": {
                            "fullName": "Asha Customer",
                            "email": "asha@example.com",
                            "password": "StrongPassword123!",
                            "role": "CUSTOMER"
                          }
                        }
                      }
                    },
                    "responses": {
                      "201": {
                        "description": "Created",
                        "content": { "application/json": { "schema": { "$ref": "#/components/schemas/AuthResponse" } } }
                      },
                      "403": { "description": "Self-registration as ADMIN is forbidden", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/ApiErrorResponse" } } } }
                    }
                  }
                },
                "/api/auth/login": {
                  "post": {
                    "tags": ["Auth"],
                    "summary": "Login with email and password",
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/LoginRequest" },
                          "example": { "email": "asha@example.com", "password": "StrongPassword123!" }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/AuthResponse" } } } },
                      "401": { "description": "Invalid credentials", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/ApiErrorResponse" } } } }
                    }
                  }
                },
                "/api/auth/refresh": {
                  "post": {
                    "tags": ["Auth"],
                    "summary": "Rotate refresh token (with reuse detection)",
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": {
                            "type": "object",
                            "required": ["refreshToken"],
                            "properties": { "refreshToken": { "type": "string" } }
                          }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/AuthResponse" } } } },
                      "401": { "description": "Invalid or reused refresh token" }
                    }
                  }
                },
                "/api/auth/logout": {
                  "post": {
                    "tags": ["Auth"],
                    "summary": "Revoke refresh and access tokens",
                    "responses": { "204": { "description": "No Content" } }
                  }
                },
                "/api/auth/me": {
                  "get": {
                    "tags": ["Auth"],
                    "summary": "Get authenticated user profile",
                    "responses": { "200": { "description": "OK" }, "401": { "description": "Unauthorized" } }
                  }
                },
                "/api/users": {
                  "get": { "tags": ["Users"], "summary": "List users (ADMIN only)", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } },
                  "post": { "tags": ["Users"], "summary": "Create user (ADMIN only)", "responses": { "201": { "description": "Created" }, "403": { "description": "ADMIN required" } } }
                },
                "/api/restaurants": {
                  "get": { "tags": ["Restaurants"], "summary": "List restaurants (paginated)", "responses": { "200": { "description": "OK" } } },
                  "post": { "tags": ["Restaurants"], "summary": "Create restaurant (RESTAURANT or ADMIN)", "responses": { "201": { "description": "Created" } } }
                },
                "/api/restaurants/{id}/menu": {
                  "get": {
                    "tags": ["Restaurants"],
                    "summary": "List menu items for a restaurant (use item.id as menuItemId when creating orders)",
                    "parameters": [
                      { "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } },
                      { "name": "availableOnly", "in": "query", "required": false, "schema": { "type": "boolean", "default": false } }
                    ],
                    "responses": {
                      "200": {
                        "description": "Array of menu items",
                        "content": {
                          "application/json": {
                            "schema": { "type": "array", "items": { "$ref": "#/components/schemas/MenuItemResponse" } },
                            "example": [{
                              "id": "6b7920f6-e12c-46e9-9e2f-5233bb9c4f2e",
                              "restaurantId": "3e025dcb-6ba3-4d97-8ea8-de0cac95f2c0",
                              "name": "Eval Combo",
                              "category": "Mains",
                              "price": 199.00,
                              "available": true,
                              "veg": true
                            }]
                          }
                        }
                      }
                    }
                  }
                },
                "/api/orders": {
                  "post": {
                    "tags": ["Orders"],
                    "summary": "Create order (idempotent via Idempotency-Key header)",
                    "parameters": [
                      { "name": "Idempotency-Key", "in": "header", "required": true, "schema": { "type": "string" }, "example": "order-key-001" }
                    ],
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/CreateOrderRequest" },
                          "example": {
                            "restaurantId": "3e025dcb-6ba3-4d97-8ea8-de0cac95f2c0",
                            "items": [{ "menuItemId": "6b7920f6-e12c-46e9-9e2f-5233bb9c4f2e", "quantity": 2 }],
                            "deliveryAddress": "200 Indiranagar, Bengaluru",
                            "deliveryLatitude": 12.9784,
                            "deliveryLongitude": 77.6408,
                            "notes": "Ring bell"
                          }
                        }
                      }
                    },
                    "responses": {
                      "201": { "description": "Created", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/OrderResponse" } } } },
                      "200": { "description": "Idempotent replay", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/OrderResponse" } } } },
                      "400": { "description": "Missing Idempotency-Key or validation error", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/ApiErrorResponse" } } } }
                    }
                  }
                },
                "/api/orders/{id}": {
                  "get": {
                    "tags": ["Orders"],
                    "summary": "Get order JSON (includes id, status, total)",
                    "parameters": [{ "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } }],
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/OrderResponse" } } } },
                      "403": { "description": "Forbidden" },
                      "404": { "description": "Not Found" }
                    }
                  }
                },
                "/api/orders/{id}/status": {
                  "post": {
                    "tags": ["Orders"],
                    "summary": "Transition order status via state machine",
                    "parameters": [{ "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } }],
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/UpdateOrderStatusRequest" },
                          "example": { "status": "READY", "reason": "Food packed" }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/OrderResponse" } } } },
                      "409": { "description": "Illegal transition or payment required", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/ApiErrorResponse" } } } }
                    }
                  }
                },
                "/api/orders/{id}/track": {
                  "get": {
                    "tags": ["Tracking"],
                    "summary": "Subscribe to live SSE stream (snapshot, status, rider location, ETA)",
                    "parameters": [{ "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } }],
                    "responses": {
                      "200": { "description": "text/event-stream", "content": { "text/event-stream": { "schema": { "type": "string" } } } },
                      "401": { "description": "Unauthorized" },
                      "403": { "description": "Forbidden" },
                      "404": { "description": "Order not found" }
                    }
                  }
                },
                "/api/riders/{id}/location": {
                  "post": {
                    "tags": ["Riders"],
                    "summary": "Ingest rider location ping (every 5s; silent 60s -> OFFLINE)",
                    "parameters": [{ "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } }],
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/RiderLocationRequest" },
                          "example": { "latitude": 12.9716, "longitude": 77.5946 }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/RiderLocationResponse" } } } }
                    }
                  }
                },
                "/api/riders/{id}/offers": {
                  "get": {
                    "tags": ["Dispatch"],
                    "summary": "Get active pending dispatch offers for rider",
                    "parameters": [{ "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } }],
                    "responses": {
                      "200": {
                        "description": "OK",
                        "content": {
                          "application/json": {
                            "schema": { "$ref": "#/components/schemas/RiderOffersResponse" },
                            "example": { "offers": [{ "offer_id": "1b334de4-245f-4eb9-b449-0f5c93b484de", "order_id": "40ae0325-7617-4032-9031-be50ac982287" }] }
                          }
                        }
                      }
                    }
                  }
                },
                "/api/riders/{id}/offers/{offerId}/accept": {
                  "post": {
                    "tags": ["Dispatch"],
                    "summary": "Atomically accept dispatch offer (race-safe, 30s TTL, idempotent repeat accept by same rider)",
                    "parameters": [
                      { "name": "id", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } },
                      { "name": "offerId", "in": "path", "required": true, "schema": { "type": "string", "format": "uuid" } }
                    ],
                    "responses": {
                      "200": { "description": "Accepted", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/AcceptOfferResponse" } } } },
                      "409": { "description": "Expired, already assigned, or at capacity", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/ApiErrorResponse" } } } }
                    }
                  }
                },
                "/api/dispatch/surge": {
                  "get": { "tags": ["Dispatch"], "summary": "Current surge multiplier, waiting orders, and effective dispatch radius", "responses": { "200": { "description": "OK" } } }
                },
                "/api/payments/webhook": {
                  "post": {
                    "tags": ["Payments"],
                    "summary": "Signed payment webhook (X-Signature: t=<unix>,v1=<hex HMAC-SHA256>)",
                    "parameters": [
                      { "name": "X-Signature", "in": "header", "required": true, "schema": { "type": "string" }, "example": "t=1700000000,v1=<hex>" }
                    ],
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/PaymentWebhookPayload" },
                          "example": {
                            "id": "evt_1001",
                            "type": "payment.succeeded",
                            "data": { "order_id": "40ae0325-7617-4032-9031-be50ac982287", "amount": 398.00 }
                          }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "Processed or duplicate" },
                      "400": { "description": "Missing or mismatched amount / invalid payload" },
                      "401": { "description": "Invalid, missing, or replayed signature" }
                    }
                  }
                },
                "/api/support/ask": {
                  "post": {
                    "tags": ["AI Support"],
                    "summary": "Grounded customer delivery assistant (orderId optional; defaults to caller's latest active order)",
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/SupportRequest" },
                          "example": { "question": "Where is my order?" }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/SupportResponse" } } } },
                      "403": { "description": "Forbidden" }
                    }
                  }
                },
                "/api/support/history": {
                  "get": { "tags": ["AI Support"], "summary": "Authenticated customer's paginated support history", "responses": { "200": { "description": "OK" } } }
                },
                "/api/admin/ai/ask": { "post": { "tags": ["AI Admin"], "summary": "ADMIN operations intelligence Q&A", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/admin/ai/delays": { "get": { "tags": ["AI Admin"], "summary": "ADMIN list of classified delivery delays", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/admin/ai/insights": { "get": { "tags": ["AI Admin"], "summary": "ADMIN aggregated delivery delay and demand insights", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/admin/ai/analyze/{orderId}": { "post": { "tags": ["AI Admin"], "summary": "ADMIN trigger idempotent delay classification for an order", "responses": { "200": { "description": "OK" }, "403": { "description": "ADMIN required" } } } },
                "/api/eval/actors": {
                  "post": {
                    "tags": ["Eval"],
                    "summary": "Seed riders, restaurants (with default menu item), and customers (requires EVAL_ENABLED=true)",
                    "requestBody": {
                      "required": true,
                      "content": {
                        "application/json": {
                          "schema": { "$ref": "#/components/schemas/EvalActorsRequest" },
                          "example": { "riders": 5, "restaurants": 2, "customers": 3, "near": { "lat": 12.9716, "lng": 77.5946 }, "rider_capacity": 2 }
                        }
                      }
                    },
                    "responses": {
                      "200": { "description": "OK", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/EvalActorsResponse" } } } },
                      "404": { "description": "EVAL_DISABLED" }
                    }
                  }
                }
              },
              "components": {
                "securitySchemes": {
                  "bearerAuth": { "type": "http", "scheme": "bearer", "bearerFormat": "JWT" }
                },
                "schemas": {
                  "ApiErrorResponse": {
                    "type": "object",
                    "properties": {
                      "timestamp": { "type": "string", "format": "date-time" },
                      "status": { "type": "integer" },
                      "error": { "type": "string" },
                      "code": { "type": "string" },
                      "message": { "type": "string" },
                      "path": { "type": "string" },
                      "details": { "type": "object" }
                    }
                  },
                  "RegisterRequest": {
                    "type": "object",
                    "required": ["fullName", "email", "password"],
                    "properties": {
                      "fullName": { "type": "string" },
                      "email": { "type": "string", "format": "email" },
                      "phone": { "type": "string" },
                      "password": { "type": "string", "minLength": 8 },
                      "role": { "type": "string", "enum": ["CUSTOMER", "RESTAURANT", "RIDER"] }
                    }
                  },
                  "LoginRequest": {
                    "type": "object",
                    "required": ["email", "password"],
                    "properties": {
                      "email": { "type": "string", "format": "email" },
                      "password": { "type": "string" }
                    }
                  },
                  "AuthResponse": {
                    "type": "object",
                    "properties": {
                      "accessToken": { "type": "string" },
                      "refreshToken": { "type": "string" },
                      "tokenType": { "type": "string", "example": "Bearer" },
                      "user": { "type": "object" }
                    }
                  },
                  "MenuItemResponse": {
                    "type": "object",
                    "properties": {
                      "id": { "type": "string", "format": "uuid" },
                      "restaurantId": { "type": "string", "format": "uuid" },
                      "name": { "type": "string" },
                      "category": { "type": "string" },
                      "price": { "type": "number", "format": "double" },
                      "available": { "type": "boolean" },
                      "veg": { "type": "boolean" }
                    }
                  },
                  "CreateOrderRequest": {
                    "type": "object",
                    "required": ["restaurantId", "items"],
                    "oneOf": [
                      { "required": ["deliveryAddressId"] },
                      { "required": ["deliveryAddress", "deliveryLatitude", "deliveryLongitude"] }
                    ],
                    "description": "Provide deliveryAddressId OR deliveryAddress + deliveryLatitude + deliveryLongitude.",
                    "properties": {
                      "restaurantId": { "type": "string", "format": "uuid" },
                      "items": {
                        "type": "array",
                        "minItems": 1,
                        "items": {
                          "type": "object",
                          "required": ["menuItemId", "quantity"],
                          "properties": {
                            "menuItemId": { "type": "string", "format": "uuid" },
                            "quantity": { "type": "integer", "minimum": 1, "maximum": 50 }
                          }
                        }
                      },
                      "deliveryAddressId": { "type": "string", "format": "uuid" },
                      "deliveryAddress": { "type": "string" },
                      "deliveryLatitude": { "type": "number", "format": "double" },
                      "deliveryLongitude": { "type": "number", "format": "double" },
                      "notes": { "type": "string" }
                    }
                  },
                  "OrderResponse": {
                    "type": "object",
                    "required": ["id", "status", "total"],
                    "properties": {
                      "id": { "type": "string", "format": "uuid" },
                      "status": { "type": "string", "enum": ["PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"] },
                      "paymentStatus": { "type": "string", "enum": ["PENDING", "SUCCEEDED", "FAILED"] },
                      "total": { "type": "number", "format": "double" },
                      "riderId": { "type": "string", "format": "uuid", "nullable": true }
                    }
                  },
                  "UpdateOrderStatusRequest": {
                    "type": "object",
                    "required": ["status"],
                    "properties": {
                      "status": { "type": "string", "enum": ["ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"] },
                      "reason": { "type": "string" }
                    }
                  },
                  "RiderLocationRequest": {
                    "type": "object",
                    "description": "Accepts either {latitude, longitude} or {lat, lng}.",
                    "required": ["latitude", "longitude"],
                    "properties": {
                      "latitude": { "type": "number", "minimum": -90, "maximum": 90, "description": "Alias: lat" },
                      "longitude": { "type": "number", "minimum": -180, "maximum": 180, "description": "Alias: lng" },
                      "lat": { "type": "number", "minimum": -90, "maximum": 90 },
                      "lng": { "type": "number", "minimum": -180, "maximum": 180 }
                    }
                  },
                  "RiderLocationResponse": {
                    "type": "object",
                    "properties": {
                      "riderId": { "type": "string", "format": "uuid" },
                      "latitude": { "type": "number" },
                      "longitude": { "type": "number" },
                      "updatedAt": { "type": "string", "format": "date-time" }
                    }
                  },
                  "RiderOffersResponse": {
                    "type": "object",
                    "properties": {
                      "offers": {
                        "type": "array",
                        "items": {
                          "type": "object",
                          "properties": {
                            "offer_id": { "type": "string", "format": "uuid" },
                            "order_id": { "type": "string", "format": "uuid" }
                          }
                        }
                      }
                    }
                  },
                  "AcceptOfferResponse": {
                    "type": "object",
                    "properties": {
                      "offerId": { "type": "string", "format": "uuid" },
                      "orderId": { "type": "string", "format": "uuid" },
                      "riderId": { "type": "string", "format": "uuid" },
                      "offerStatus": { "type": "string" },
                      "batched": { "type": "boolean" },
                      "batchedWithOrderId": { "type": "string", "format": "uuid", "nullable": true },
                      "surgeMultiplier": { "type": "number" },
                      "respondedAt": { "type": "string", "format": "date-time" }
                    }
                  },
                  "PaymentWebhookPayload": {
                    "type": "object",
                    "required": ["id", "type", "data"],
                    "properties": {
                      "id": { "type": "string" },
                      "type": { "type": "string", "example": "payment.succeeded" },
                      "data": {
                        "type": "object",
                        "required": ["order_id", "amount"],
                        "properties": {
                          "order_id": { "type": "string", "format": "uuid" },
                          "amount": { "type": "number", "format": "double" }
                        }
                      }
                    }
                  },
                  "SupportRequest": {
                    "type": "object",
                    "required": ["question"],
                    "properties": {
                      "orderId": { "type": "string", "format": "uuid", "nullable": true, "description": "Optional; defaults to caller's latest active order" },
                      "question": { "type": "string", "maxLength": 500 }
                    }
                  },
                  "SupportResponse": {
                    "type": "object",
                    "properties": {
                      "orderId": { "type": "string", "format": "uuid", "nullable": true },
                      "answer": { "type": "string" },
                      "orderStatus": { "type": "string", "nullable": true },
                      "etaMinutes": { "type": "integer", "nullable": true },
                      "delayReason": { "type": "string" },
                      "source": { "type": "string" },
                      "grounded": { "type": "boolean" }
                    }
                  },
                  "EvalActorsRequest": {
                    "type": "object",
                    "properties": {
                      "riders": { "type": "integer" },
                      "restaurants": { "type": "integer" },
                      "customers": { "type": "integer" },
                      "rider_capacity": { "type": "integer" },
                      "near": {
                        "type": "object",
                        "properties": {
                          "lat": { "type": "number" },
                          "lng": { "type": "number" }
                        }
                      }
                    }
                  },
                  "EvalActorsResponse": {
                    "type": "object",
                    "properties": {
                      "riders": { "type": "array", "items": { "type": "object", "properties": { "id": { "type": "string" }, "token": { "type": "string" }, "capacity": { "type": "integer" } } } },
                      "restaurants": { "type": "array", "items": { "type": "object", "properties": { "id": { "type": "string" }, "token": { "type": "string" } } } },
                      "customers": { "type": "array", "items": { "type": "object", "properties": { "id": { "type": "string" }, "token": { "type": "string" } } } }
                    }
                  }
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
              <title>OrderPulse API Docs</title>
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

    @GetMapping("/")
    public ResponseEntity<Void> rootRedirect() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create("/docs"))
                .build();
    }

    @GetMapping(value = "/v3/api-docs", produces = MediaType.APPLICATION_JSON_VALUE)
    public String openApiJson() {
        return OPENAPI_JSON;
    }

    @GetMapping(value = "/docs", produces = MediaType.TEXT_HTML_VALUE)
    public String swaggerUi() {
        return DOCS_HTML;
    }
}
