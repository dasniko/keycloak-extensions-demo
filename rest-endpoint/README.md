# Keycloak REST resource/endpoint extension

Demo implementation for custom REST resources within Keycloak, public (unauthenticated) and secured (authenticated) endpoints.

The endpoints are available in every realm:

    /realms/{realm-name}/{provider-id}/{resource-path}

Admin endpoints, secured by the admin permissions of the realm, are available at:

    /admin/realms/{realm-name}/{provider-id}/{resource-path}

## OpenAPI definition

Every build generates an OpenAPI definition of all endpoints of this module (in the `process-classes` phase) to:

    target/openapi/openapi.yaml
    target/openapi/openapi.json

The `smallrye-open-api-maven-plugin` creates it from the JAX-RS and MicroProfile OpenAPI annotations, the same way Keycloak does it
for its Admin REST API.

To add a new resource class:

1. Add the class with its base path to `scanResourceClasses` in the `pom.xml`. Don't annotate the class itself with `@Path`.
2. Annotate the methods with `@Operation`, `@APIResponse` and, if secured, `@SecurityRequirement(name = "bearerAuth")`.
3. Declare the `{realm}` path parameter with `@Parameter` on every method.
4. Add the operations to `OpenApiDefinitionTest`.
