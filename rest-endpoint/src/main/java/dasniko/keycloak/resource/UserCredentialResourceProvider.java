package dasniko.keycloak.resource;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.keycloak.credential.CredentialModel;
import org.keycloak.models.AccountRoles;
import org.keycloak.models.Constants;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.SubjectCredentialManager;
import org.keycloak.models.credential.PasswordCredentialModel;
import org.keycloak.services.managers.Auth;
import org.keycloak.services.resource.RealmResourceProvider;

@Tag(name = "User Credentials", description = "Manage the credentials of the authenticated user")
public class UserCredentialResourceProvider implements RealmResourceProvider {

	private final Auth auth;

	public UserCredentialResourceProvider(KeycloakSession session) {
		this.auth = AuthHelper.getAuth(session, Constants.ACCOUNT_MANAGEMENT_CLIENT_ID, auth -> auth.token().hasAudience(Constants.ACCOUNT_MANAGEMENT_CLIENT_ID));
	}

	@Override
	public Object getResource() {
		return this;
	}

	@Override
	public void close() {
	}

	@POST
	@Path("{credentialId}/setAsDefault")
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	@Operation(
		summary = "Set a credential as default",
		description = "Moves the password credential of the authenticated user behind the given credential, "
			+ "so that the latter becomes the preferred one."
	)
	@Parameter(name = "realm", in = ParameterIn.PATH, required = true, description = "Realm name",
		schema = @Schema(type = SchemaType.STRING))
	@SecurityRequirement(name = "bearerAuth")
	@APIResponse(responseCode = "204", description = "Credential order updated")
	@APIResponse(responseCode = "400", description = "User has no password credential")
	@APIResponse(responseCode = "401", description = "Missing or invalid bearer token")
	@APIResponse(responseCode = "403", description = "Token lacks the audience account or the role manage-account")
	public Response setDefaultCredential(
		@Parameter(description = "ID of the credential to become the default") @PathParam("credentialId") String credentialId) {
		auth.require(AccountRoles.MANAGE_ACCOUNT);

		SubjectCredentialManager cm = auth.getUser().credentialManager();
		CredentialModel passwordCredential = cm.getStoredCredentialsByTypeStream(PasswordCredentialModel.TYPE).findFirst().orElse(null);
		if (passwordCredential != null) {
			cm.moveStoredCredentialTo(credentialId, passwordCredential.getId());
			return Response.noContent().build();
		}
		return Response.status(Response.Status.BAD_REQUEST).build();
	}

}
