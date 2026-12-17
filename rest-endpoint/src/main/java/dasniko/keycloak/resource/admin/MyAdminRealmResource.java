package dasniko.keycloak.resource.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.cache.UserCache;
import org.keycloak.services.resources.admin.fgap.AdminPermissionEvaluator;
import org.keycloak.services.resources.admin.fgap.UserPermissionEvaluator;

import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@Tag(name = "Users (Admin)", description = "Custom user administration endpoints")
public class MyAdminRealmResource {

	public record UserEntry(String username) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record RequiredActionRequest(
		@Schema(description = "ID of the required action to add, nothing is changed if omitted", examples = "UPDATE_PASSWORD")
		String action,
		@Schema(description = "Search term to select the users, all users if omitted", defaultValue = "*")
		String search) {
	}

	private final KeycloakSession session;
	private final RealmModel realm;
	private final AdminPermissionEvaluator auth;

	@GET
	@Path("users")
	@Produces(MediaType.APPLICATION_JSON)
	@Operation(summary = "List all users", description = "Returns the usernames of all users of the realm, except service accounts.")
	@Parameter(name = "realm", in = ParameterIn.PATH, required = true, description = "Realm name",
		schema = @Schema(type = SchemaType.STRING))
	@SecurityRequirement(name = "bearerAuth")
	@APIResponse(responseCode = "200", description = "List of users",
		content = @Content(schema = @Schema(type = SchemaType.ARRAY, implementation = UserEntry.class)))
	@APIResponse(responseCode = "401", description = "Missing or invalid bearer token")
	@APIResponse(responseCode = "403", description = "Missing permission to query users")
	public Response getListOfUsers() {
		// do the authorization with the existing admin permissions (e.g. realm management roles)
		final UserPermissionEvaluator userPermissionEvaluator = auth.users();
		userPermissionEvaluator.requireQuery();

		// collect/manipulate data accordingly to your requirements
		List<UserEntry> userList = session.users()
			.searchForUserStream(realm, Map.of(UserModel.SEARCH, "*"))
			.filter(userModel -> userModel.getServiceAccountClientLink() == null)
			.map(userModel -> new UserEntry(userModel.getUsername()))
			.toList();

		// then return the desired result
		return Response.ok(userList).build();
	}

	@PUT
	@Path("users/required-action")
	@Consumes(MediaType.APPLICATION_JSON)
	@Operation(
		summary = "Add a required action to multiple users",
		description = "Adds the required action to all users matching the search term, except service accounts."
	)
	@Parameter(name = "realm", in = ParameterIn.PATH, required = true, description = "Realm name",
		schema = @Schema(type = SchemaType.STRING))
	@SecurityRequirement(name = "bearerAuth")
	@APIResponse(responseCode = "204", description = "Request processed")
	@APIResponse(responseCode = "401", description = "Missing or invalid bearer token")
	@APIResponse(responseCode = "403", description = "Missing permission to manage users")
	public Response bulkAddRequiredAction(RequiredActionRequest payload) {
		// do the authorization with the existing admin permissions
		final UserPermissionEvaluator userPermissionEvaluator = auth.users();
		userPermissionEvaluator.requireManage();

		// search users and iterate over the result to add the required action
		if (payload.action() != null) {
			String search = payload.search() != null ? payload.search() : "*";
			session.users()
				.searchForUserStream(realm, Map.of(UserModel.SEARCH, search))
				.filter(userModel -> userModel.getServiceAccountClientLink() == null)
				.forEach(user -> user.addRequiredAction(payload.action()));
		}

		return Response.noContent().build();
	}

	@DELETE
	@Path("users/{userId}/invalidate")
	@Operation(summary = "Invalidate a cached user", description = "Evicts the user from the user cache of the realm.")
	@Parameter(name = "realm", in = ParameterIn.PATH, required = true, description = "Realm name",
		schema = @Schema(type = SchemaType.STRING))
	@SecurityRequirement(name = "bearerAuth")
	@APIResponse(responseCode = "204", description = "User evicted from the cache")
	@APIResponse(responseCode = "401", description = "Missing or invalid bearer token")
	@APIResponse(responseCode = "403", description = "Missing permission to manage users")
	@APIResponse(responseCode = "404", description = "User not found")
	public Response invalidateUser(@Parameter(description = "ID of the user") @PathParam("userId") String userId) {
		// do the authorization with the existing admin permissions
		final UserPermissionEvaluator userPermissionEvaluator = auth.users();
		userPermissionEvaluator.requireManage();

		// search user with a given userId
		UserModel user = session.users().getUserById(realm, userId);
		if (user == null) {
			return Response.status(Response.Status.NOT_FOUND).build();
		}

		// evict user in current realm from cache
		UserCache userCache = session.getProvider(UserCache.class);
		if (userCache != null) {
			userCache.evict(realm, user);
		}

		return Response.noContent().build();
	}

}
