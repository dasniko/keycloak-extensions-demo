package dasniko.keycloak.resource;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityScheme;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.keycloak.models.KeycloakSession;
import org.keycloak.services.managers.Auth;
import org.keycloak.services.resource.RealmResourceProvider;

/**
 * @author Niko Köbler, https://www.n-k.de, @dasniko
 */
@RequiredArgsConstructor
@Tag(name = "Hello", description = "Public and authenticated hello endpoints")
@SecurityScheme(securitySchemeName = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer",
	bearerFormat = "JWT", description = "Keycloak access token")
public class MyResourceProvider implements RealmResourceProvider {

	public record HelloResponse(String hello) {
	}

	private final KeycloakSession session;

	@Override
	public Object getResource() {
		return this;
	}

	@Override
	public void close() {
	}

	@GET
	@Path("hello")
	@Produces(MediaType.APPLICATION_JSON)
	@Operation(
		summary = "Public hello endpoint",
		description = "This endpoint returns hello and the name of the requested realm."
	)
	@Parameter(name = "realm", in = ParameterIn.PATH, required = true, description = "Realm name",
		schema = @Schema(type = SchemaType.STRING))
	@APIResponse(responseCode = "200", description = "Name of the requested realm",
		content = @Content(schema = @Schema(implementation = HelloResponse.class)))
	public Response helloAnonymous() {
		return Response.ok(new HelloResponse(session.getContext().getRealm().getName())).build();
	}

	@GET
	@Path("hello-auth")
	@Produces(MediaType.APPLICATION_JSON)
	@Operation(
		summary = "Authenticated hello endpoint",
		description = "This endpoint returns hello and the username of the authenticated user. "
			+ "The token must be issued for the client admin-cli."
	)
	@Parameter(name = "realm", in = ParameterIn.PATH, required = true, description = "Realm name",
		schema = @Schema(type = SchemaType.STRING))
	@SecurityRequirement(name = "bearerAuth")
	@APIResponse(responseCode = "200", description = "Username of the authenticated user",
		content = @Content(schema = @Schema(implementation = HelloResponse.class)))
	@APIResponse(responseCode = "401", description = "Missing or invalid bearer token")
	@APIResponse(responseCode = "403", description = "Token was not issued for the client admin-cli")
	public Response helloAuthenticated() {
		Auth auth = AuthHelper.getAuth(session, authResult -> authResult.token().getIssuedFor().equals("admin-cli"));
		return Response.ok(new HelloResponse(auth.getUser().getUsername())).build();
	}

}
