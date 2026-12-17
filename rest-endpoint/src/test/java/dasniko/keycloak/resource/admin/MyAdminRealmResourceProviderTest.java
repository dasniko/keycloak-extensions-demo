package dasniko.keycloak.resource.admin;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.AccessTokenResponse;
import org.keycloak.representations.idm.UserRepresentation;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers
public class MyAdminRealmResourceProviderTest {

	@Container
	private static final KeycloakContainer keycloak =
		new KeycloakContainer("quay.io/keycloak/keycloak:nightly").withDefaultProviderClasses();

	@Test
	public void testEndpoint() {
		Keycloak keycloakClient = keycloak.getKeycloakAdminClient();
		AccessTokenResponse accessTokenResponse = keycloakClient.tokenManager().getAccessToken();

		given().baseUri(keycloak.getAuthServerUrl())
			.basePath("/admin/realms/master/" + MyAdminRealmResourceProvider.PROVIDER_ID)
			.auth().oauth2(accessTokenResponse.getToken())
			.when().get("users")
			.then().statusCode(200)
			.body("size()", is(1));
	}

	@Test
	public void testBulkAddRequiredAction() {
		Keycloak keycloakClient = keycloak.getKeycloakAdminClient();
		UsersResource users = keycloakClient.realm("master").users();

		UserRepresentation user = new UserRepresentation();
		user.setUsername("fred");
		user.setEnabled(true);
		users.create(user).close();
		String userId = users.searchByUsername("fred", true).getFirst().getId();

		try {
			given().baseUri(keycloak.getAuthServerUrl())
				.basePath("/admin/realms/master/" + MyAdminRealmResourceProvider.PROVIDER_ID)
				.auth().oauth2(keycloakClient.tokenManager().getAccessTokenString())
				.contentType("application/json")
				.body(Map.of("action", "UPDATE_PASSWORD", "search", "fred", "unknown", "ignored"))
				.when().put("users/required-action")
				.then().statusCode(204);

			assertEquals(List.of("UPDATE_PASSWORD"), users.get(userId).toRepresentation().getRequiredActions());
		} finally {
			users.delete(userId).close();
		}
	}

}
