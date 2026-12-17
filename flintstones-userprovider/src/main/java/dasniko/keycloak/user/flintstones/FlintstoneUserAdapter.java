package dasniko.keycloak.user.flintstones;

import dasniko.keycloak.user.flintstones.mappers.AttributeMapping;
import dasniko.keycloak.user.flintstones.mappers.AttributeMappings;
import dasniko.keycloak.user.flintstones.repo.FlintstoneUser;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.keycloak.common.util.MultivaluedHashMap;
import org.keycloak.component.ComponentModel;
import org.keycloak.models.GroupModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.ModelException;
import org.keycloak.models.RealmModel;
import org.keycloak.models.RoleModel;
import org.keycloak.models.UserModel;
import org.keycloak.storage.StorageId;
import org.keycloak.storage.adapter.AbstractUserAdapterFederatedStorage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * @author Niko Köbler, http://www.n-k.de, @dasniko
 */
@Slf4j
@Getter
public class FlintstoneUserAdapter extends AbstractUserAdapterFederatedStorage {

	private final FlintstoneUser user;

	private MultivaluedHashMap<String, String> federatedAttributes;

	private boolean dirty;

	public FlintstoneUserAdapter(KeycloakSession session, RealmModel realm, ComponentModel model, FlintstoneUser user) {
		super(session, realm, model);
		this.storageId = new StorageId(storageProviderModel.getId(), user.getId());
		this.user = user;
	}

	@Override
	public String getUsername() {
		return user.getUsername();
	}

	@Override
	public void setUsername(String username) {
		markDirty(username, user.getUsername());
		user.setUsername(username);
	}

	@Override
	public String getFirstName() {
		return user.getFirstName();
	}

	@Override
	public void setFirstName(String firstName) {
		markDirty(firstName, user.getFirstName());
		user.setFirstName(firstName);
	}

	@Override
	public String getLastName() {
		return user.getLastName();
	}

	@Override
	public void setLastName(String lastName) {
		markDirty(lastName, user.getLastName());
		user.setLastName(lastName);
	}

	@Override
	public String getEmail() {
		return user.getEmail();
	}

	@Override
	public void setEmail(String email) {
		markDirty(email, user.getEmail());
		user.setEmail(email);
	}

	@Override
	public boolean isEmailVerified() {
		boolean trustEmail = storageProviderModel.get(FlintstonesUserStorageProviderFactory.TRUST_EMAIL, false);
		return trustEmail || user.isEmailVerified();
	}

	@Override
	public void setEmailVerified(boolean verified) {
		markDirty(verified, user.isEmailVerified());
		user.setEmailVerified(verified);
	}

	@Override
	public boolean isEnabled() {
		return user.isEnabled();
	}

	@Override
	public void setEnabled(boolean enabled) {
		markDirty(enabled, user.isEnabled());
		user.setEnabled(enabled);
	}

	@Override
	public Long getCreatedTimestamp() {
		return user.getCreated();
	}

	@Override
	public void setCreatedTimestamp(Long timestamp) {
		user.setCreated(timestamp);
	}

	@Override
	public void setAttribute(String name, List<String> values) {
		String value = values != null && !values.isEmpty() ? values.getFirst() : null;
		switch (name) {
			case UserModel.USERNAME -> setUsername(value);
			case UserModel.LAST_NAME -> setLastName(value);
			case UserModel.FIRST_NAME -> setFirstName(value);
			case UserModel.EMAIL -> setEmail(value);
			default -> {
				AttributeMapping mapping = findMapping(name);
				if (mapping == null) {
					super.setAttribute(name, values);
					updateFederatedAttributes(name, values);
				} else {
					writeMappedAttribute(mapping, values);
				}
			}
		}
	}

	@Override
	public void removeAttribute(String name) {
		AttributeMapping mapping = findMapping(name);
		if (mapping == null) {
			super.removeAttribute(name);
			updateFederatedAttributes(name, null);
		} else {
			writeMappedAttribute(mapping, null);
		}
	}

	@Override
	public void setSingleAttribute(String name, String value) {
		setAttribute(name, value == null ? null : List.of(value));
	}

	@Override
	public String getFirstAttribute(String name) {
		return getAttributeStream(name).findFirst().orElse(null);
	}

	@Override
	public Stream<String> getAttributeStream(String name) {
		// resolve a mapped attribute directly instead of getAttributes(), which converts every mapping and copies the federated attributes
		// only to discard all but one, and Keycloak asks for single attributes many times per request
		AttributeMapping mapping = findMapping(name);
		if (mapping != null) {
			return readMappedAttribute(mapping).stream();
		}

		return switch (name) {
			case UserModel.USERNAME -> Stream.ofNullable(getUsername());
			case UserModel.EMAIL -> Stream.ofNullable(getEmail());
			case UserModel.FIRST_NAME -> Stream.ofNullable(getFirstName());
			case UserModel.LAST_NAME -> Stream.ofNullable(getLastName());
			default -> cachedFederatedAttributes().getOrDefault(name, List.of()).stream();
		};
	}

	@Override
	public Map<String, List<String>> getAttributes() {
		MultivaluedHashMap<String, String> attributes = new MultivaluedHashMap<>(cachedFederatedAttributes());
		attributes.add(UserModel.USERNAME, getUsername());
		attributes.add(UserModel.EMAIL, getEmail());
		attributes.add(UserModel.FIRST_NAME, getFirstName());
		attributes.add(UserModel.LAST_NAME, getLastName());
		for (AttributeMapping mapping : mappings()) {
			List<String> values = readMappedAttribute(mapping);
			if (!values.isEmpty()) {
				attributes.put(mapping.name(), values);
			}
		}
		return attributes;
	}

	@Override
	protected Set<GroupModel> getGroupsInternal() {
		Set<GroupModel> groups = new HashSet<>();
		if (user.getGroups() != null) {
			for (String groupName : user.getGroups()) {
				GroupModel group = session.groups().getGroupByName(realm, null, groupName);
				if (group == null) {
					group = session.groups().createGroup(realm, groupName);
				}
				groups.add(group);
			}
		}
		return groups;
	}

	@Override
	protected Set<RoleModel> getRoleMappingsInternal() {
		Set<RoleModel> roles = new HashSet<>();
		if (user.getRoles() != null) {
			for (String roleName : user.getRoles()) {
				RoleModel role = session.roles().getRealmRole(realm, roleName);
				if (role == null) {
					role = session.roles().addRealmRole(realm, roleName);
				}
				roles.add(role);
			}
		}
		return roles;
	}

	private void markDirty(Object current, Object next) {
		dirty = dirty || !Objects.equals(current, next);
	}

	private List<AttributeMapping> mappings() {
		return AttributeMappings.get(storageProviderModel);
	}

	private AttributeMapping findMapping(String name) {
		return AttributeMappings.byName(storageProviderModel).get(name);
	}

	private MultivaluedHashMap<String, String> cachedFederatedAttributes() {
		if (federatedAttributes == null) {
			MultivaluedHashMap<String, String> attributes = getFederatedStorage().getAttributes(realm, this.getId());
			federatedAttributes = attributes != null ? attributes : new MultivaluedHashMap<>();
		}
		return federatedAttributes;
	}

	private void updateFederatedAttributes(String name, List<String> values) {
		if (federatedAttributes == null) {
			return;
		}
		if (values == null || values.isEmpty()) {
			federatedAttributes.remove(name);
		} else {
			federatedAttributes.put(name, new ArrayList<>(values));
		}
	}

	/**
	 * A value the external source cannot deliver in the configured shape must not break a login, so it is skipped with a warning
	 * rather than propagated.
	 */
	private List<String> readMappedAttribute(AttributeMapping mapping) {
		try {
			return mapping.toAttributeValues(user.getAttribute(mapping.field()));
		} catch (IllegalArgumentException e) {
			log.warn("Skipping attribute '{}' of user {}: field '{}' is not a valid {} ({})",
				mapping.name(), user.getId(), mapping.field(), mapping.type(), e.getMessage());
			return List.of();
		}
	}

	/**
	 * A value that cannot be written, on the other hand, is rejected — silently dropping what somebody just typed is worse than
	 * failing the update.
	 * <p>
	 * A read-only mapping updates the in-memory user but never marks it dirty.
	 */
	private void writeMappedAttribute(AttributeMapping mapping, List<String> values) {
		List<String> newValues = values == null ? List.of() : values;

		Object externalValue;
		try {
			externalValue = mapping.toExternalValue(newValues);
		} catch (IllegalArgumentException e) {
			throw new ModelException("Cannot write attribute '%s' to field '%s': %s"
				.formatted(mapping.name(), mapping.field(), e.getMessage()), e);
		}

		if (!mapping.changes(user.getAttribute(mapping.field()), newValues)) {
			return;
		}

		user.setAttribute(mapping.field(), externalValue);
		dirty = dirty || !mapping.readOnly();
	}
}
