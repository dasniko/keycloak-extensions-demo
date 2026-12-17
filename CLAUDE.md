# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Test Commands

```bash
# Build all modules (skip tests)
./mvnw clean package -DskipTests

# Build and run all tests
./mvnw clean install

# Build with parallelism (as used in CI)
./mvnw -B -U -T 1C clean install

# Run tests for a single module
./mvnw test -pl event-listener

# Run a single test class
./mvnw test -pl event-listener -Dtest=LastLoginTimeListenerTest

# Start local Keycloak with all extensions mounted
./mvnw clean package -DskipTests && docker compose up
```

Keycloak is available at `http://localhost:8080` (admin/admin) after `docker compose up`.
Remote debug port: `8787`.

## Architecture

This is a Maven multi-module project. Each module is an independent Keycloak extension (SPI implementation) packaged as a fat JAR via `maven-shade-plugin` and deployed to `/opt/keycloak/providers/`.

### SPI Registration Pattern

All providers use `@AutoService` (Google Auto Service) to generate `META-INF/services` entries automatically — no manual service file editing needed.

```java
@AutoService(EventListenerProviderFactory.class)
public class MyListenerFactory implements EventListenerProviderFactory {
    public static final String PROVIDER_ID = "my-listener";
    // implement create(), init(), postInit(), close(), getId()
}
```

### Module Overview

| Module | SPI Type |
|--------|----------|
| `event-listener` | `EventListenerProvider` |
| `authenticators` | `Authenticator` |
| `conditional-authenticators` | `ConditionalAuthenticator` |
| `requiredaction` | `RequiredActionProvider` |
| `flintstones-userprovider` | `UserStorageProvider` |
| `rest-endpoint` | `RealmResourceProvider` |
| `tokenmapper` | `ProtocolMapper` |
| `magiclink` | `Authenticator` (passwordless) |
| `actiontoken` | `ActionTokenHandler` |
| `email` | `EmailTemplateProvider` |
| `passwords` | `PasswordPolicyProvider` |
| `validators` | `ClientValidationProvider` |
| `scheduled-task` | `TimerProvider` |
| `initializer` | `RealmResourceProvider` (init-on-startup) |
| `utils` | Shared test base classes only |

### Testing

Tests use **Testcontainers** (`testcontainers-keycloak`) to spin up a real Keycloak instance. The extension JAR built by the module is mounted into the container before tests run.

Extend `TestBase` (from the `utils` module, test scope) for common helpers:
- `initTestRealm()` — create a test realm
- `requestToken()` — OAuth2 token requests
- `getUser()` / `updateUser()` — admin API helpers
- `parseToken()` — JWT decode

Realm configuration for tests lives in `src/test/resources/` as JSON import files.

Test dependencies (junit, testcontainers, htmlunit, …) must be declared per module — they are not inherited via the `provided`
`utils` dependency. When a module's providers need classes from sibling modules at runtime (e.g. `authenticators` →
`custom-sms-spi`, `requiredaction`, `utils`), mount them alongside: `withProviderClassesFrom("target/classes",
"../custom-sms-spi/target/classes", …)` (see `MfaAuthenticatorTest`). Run with `-am` so the siblings are compiled.

### Attribute mapping in `flintstones-userprovider`

Attributes beyond the core `UserModel` fields are configured, not coded. Decided against a sub-component mapper SPI (the
LDAP `ldap-mapper` pattern): the new admin console renders custom user federation providers with `CustomProviderSettings`,
which has no mappers tab, so those mappers would only be manageable via the components REST API. `UiPageProvider` would give
a list UI but is gated behind the experimental `declarative-ui` feature.

Instead: a single `attributeMappings` config property (`SCRIPT_TYPE`) holding a JSON array of mapping definitions, plus
`@JsonAnySetter`/`@JsonAnyGetter` on `FlintstoneUser` so the DTO is agnostic to the external schema. See the module README for
the format. Key pieces:

- `AttributeMappings` — parse/validate/cache; the parsed result (plus a by-name index) is cached in `ComponentModel.getNote()`,
  keyed on the raw config string so a config update invalidates it. The cache is **per `KeycloakSession`, not per config**:
  `ComponentModel.notes` is `transient` and is not carried over by `ComponentModel(ComponentModel copy)`, and
  `AbstractStorageManager.getStorageProviderModel` wraps the realm-cached model in a fresh `UserStorageProviderModel` on every
  lookup. It survives within one request because the provider instance is cached in `session.setAttribute(model.getId(), …)`.
  So it saves the repeated parses inside a request, not across them. Moving it to a factory-level map keyed on component id
  would make it persist — deliberately not done, the per-request parse is cheap and the note keeps the invalidation trivial.
- `AttributeMapping#toAttributeValues` / `#toExternalValue` — the two conversion directions.
- `FlintstonesUserStorageProvider implements UserProfileDecorator` — declares mapped attributes on the user profile, otherwise
  they are unmanaged attributes and invisible without a realm `unmanagedAttributePolicy`.
- Jackson will not honour `@JsonCreator` on the `ValueType` enum here, so `AttributeMapping.create` takes the type as a `String`
  and resolves it via `ValueType.from`. Pinned by `AttributeMappingsTest.rejectsUnknownType`.
- `SCRIPT_TYPE` on `attributeMappings` is a *rendering* choice only — it makes the admin console use its code editor
  (`ScriptComponent`, syntax highlighting, bracket matching) instead of a plain textarea, which beats a `TEXT_TYPE` box for a JSON
  document this size. Nothing executes the value: the property type is not feature-gated (the `SCRIPTS` preview feature gates
  script *providers*), and the config stays an ordinary string. The editor is hardcoded to `language="js"`, which is close enough
  for JSON.
- Complex external values are handled declaratively, not by a scripting hook. A JS transform (Nashorn/GraalJS) was considered and
  rejected: admin-editable script = code execution in the auth server, which is why Keycloak's own `SCRIPTS` feature is still
  `Type.PREVIEW`; plus Nashorn left the JDK in 15. `type: "json"` and `property` cover the cases we have. If an arbitrary
  transform is ever needed, add a *named* transform registered in Java and referenced from the config — never inline script.
- `property` supports a single level only. A dotted path (`department.manager.id`) is a deliberate TODO: read would walk the maps,
  write would rebuild the nested minimal objects. Left out because nothing needs it yet, and a dotted path is ambiguous when a
  key legitimately contains a dot.
- `property` writes use **replace** semantics: the object is rebuilt from the mapped member alone. Guarded by
  `AttributeMapping#changes`, which compares in Keycloak attribute space so an unrelated update cannot truncate the record.

- A mapping may name a user profile attribute `group`. The group has to exist in the realm's `UPConfig`: the profile payload's
  group list is built solely from that config (`UserProfileUtil.createUserProfileMetadata`), and `UserProfileFields.tsx` buckets
  attributes by matching the name against it — an undeclared group means the attribute is rendered *nowhere*, not just ungrouped.
  Hence validation on save plus an ungrouped fallback in `decorateUserProfile` for when the group is deleted later.
  Do not use the group-aware `UserProfileUtil.createAttributeMetadata` overload: it hardcodes the write condition to
  `ALWAYS_FALSE` and would make every mapped attribute read-only. Attach the group with `setAttributeGroupMetadata` instead.

- An in-memory change to a `readOnly` mapping is deliberately *not* stripped from the PUT payload when a writable attribute makes
  the user dirty in the same transaction. Restoring a snapshot of the original values was considered and declined.

Note when testing: Keycloak's user profile filters read-only attributes and never pushes unchanged attributes down to the
provider, so the adapter's `readOnly` handling and `AttributeMapping#changes` are *not* reachable from the container tests. Both
are defence-in-depth for callers that bypass the user profile and are covered by unit tests instead
(`FlintstoneUserAdapterTest`, `AttributeMappingTest`).

### Outgoing HTTP: `SimpleHttp` and Apache `RequestConfig` (`passwords`)

`HibpPasswordPolicyProvider` caps the HIBP call at 1 s via `SimpleHttp.withRequestConfig(RequestConfig)`, an Apache HttpClient
type. Keep it until Keycloak offers a non-Apache per-request timeout — dropping it silently falls back to the server-wide
default (5 s Apache, 30 s Vert.x). State on Keycloak main as of 2026-10-11:

- The Vert.x client (keycloak/keycloak#51638) is opt-in via `--features=http-client:v2` (`EXPERIMENTAL`); Apache is still the
  default. `SimpleHttp` is still Apache-based and unchanged — `getHttpClient()` returns `VertxHttpClientBridge`, which runs the
  Apache API on Vert.x.
- The bridge honours `RequestConfig`: `socketTimeout` → idle timeout and cap on the total wait, `connectionRequestTimeout` →
  TCP connect timeout, `connectTimeout` is **ignored**. Harmless here because all three are 1000 ms; keep them equal.
  A per-request `socketTimeout` overrides v2's 30 s floor on the default timeout (keycloak/keycloak#52977).
- Promotion to preview (keycloak/keycloak#53364) explicitly does *not* deprecate `SimpleHttp` or remove Apache. Watch
  keycloak/keycloak#53362 (provider-neutral SPI methods) and the planned "per-request timeout API on SimpleHttp" (mentioned in
  #52977, no issue yet) — that is the likely replacement for `withRequestConfig`.

### OpenAPI definition (`rest-endpoint`)

`smallrye-open-api-maven-plugin` generates `rest-endpoint/target/openapi/openapi.{yaml,json}` in `process-classes`. Base paths come
from the plugin option `scanResourceClasses` (class → path) in the module POM, *not* from a class-level `@Path`: Keycloak dispatches
extensions through an `Object`-returning sub-resource locator, so the scanner can't derive the path, and a class-level `@Path` was
removed in 2023 (37d7e60) because of an undocumented error. Without either, the plugin silently writes `paths: {}`.
The plugin doesn't add undeclared path parameters, hence the explicit `@Parameter(name = "realm", in = PATH)` on every method.
`OpenApiDefinitionTest` compares the result with the `PROVIDER_ID` constants; it needs a Maven build first (reads `target/openapi`).

### `LookupUserRolesMapper` (`tokenmapper`)

Roles of another user come from `TokenManager.getAccess(user, client, clientSessionCtx.getClientScopesStream())`, not from
`RoleResolveUtil` — that one is bound to the session's own user. Priority is `PRIORITY_ROLE_MAPPER + 1` (41); the audience
resolve mapper (30) runs earlier and derives `aud` from the *current* user's roles, so `aud` is corrected in the mapper itself,
if the audience mapper is active. `setClaim` can't tell access token from introspection, so "active" means included in either
(deliberate simplification; separate `transformAccessToken`/`transformIntrospectionToken` overrides would be exact but duplicate
the base class' include logic).
Claim writing is reimplemented (the `AbstractUserRoleMappingMapper` helpers are private/protected) on top of `JsonUtils`.
Tests: token introspection requires the introspecting client in `aud` (otherwise `active:false`), so the role-less test client
needs an audience mapper on itself.

### Key Conventions

- Java 21, tabs indentation, 140-char line limit (see `.editorconfig`)
- Lombok (`@Slf4j`, `@RequiredArgsConstructor`, etc.) used throughout
- Always use the latest Keycloak API — check `https://api.github.com/repos/keycloak/keycloak/releases/latest` for current version
- Fat JAR artifact naming: `${project.groupId}-${project.artifactId}.jar`
