package com.leviberga.bafafa.profile.application;

import com.leviberga.bafafa.identity.AccountSummary;
import com.leviberga.bafafa.identity.IdentityApi;
import com.leviberga.bafafa.profile.AuthorCard;
import com.leviberga.bafafa.profile.DiscoveryProfile;
import com.leviberga.bafafa.profile.ProfileApi;
import com.leviberga.bafafa.profile.domain.Profile;
import com.leviberga.bafafa.profile.domain.ProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
class DefaultProfileApi implements ProfileApi {

    private final IdentityApi identity;
    private final ProfileRepository profiles;

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, AuthorCard> cards(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, AccountSummary> accounts = identity.findAllById(accountIds);
        Map<UUID, Profile> byId = profiles.findAllById(accountIds).stream()
                .collect(Collectors.toMap(Profile::getAccountId, profile -> profile));

        Map<UUID, AuthorCard> cards = new HashMap<>();
        accounts.forEach((id, account) -> {
            Profile profile = byId.get(id);
            // O perfil nasce por evento: se ainda não existir, usamos o handle como nome.
            String displayName = profile != null ? profile.getDisplayName() : account.handle();
            String bio = profile != null ? profile.getBio() : "";
            cards.put(id, new AuthorCard(id, account.handle(), displayName, bio));
        });
        return cards;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DiscoveryProfile> search(String query, int limit) {
        String escaped = query.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return profiles.search(query, escaped + "%", "%" + escaped + "%", PageRequest.ofSize(limit))
                .stream().map(DefaultProfileApi::discoveryProfile).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, DiscoveryProfile> discoveryProfiles(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        return profiles.findAllById(accountIds).stream()
                .collect(Collectors.toMap(Profile::getAccountId, DefaultProfileApi::discoveryProfile));
    }

    @Override
    @Transactional(readOnly = true)
    public List<DiscoveryProfile> recentExcept(Collection<UUID> excludedIds, int limit) {
        return profiles.findByAccountIdNotInOrderByCreatedAtDescAccountIdDesc(excludedIds, PageRequest.ofSize(limit))
                .stream().map(DefaultProfileApi::discoveryProfile).toList();
    }

    private static DiscoveryProfile discoveryProfile(Profile profile) {
        return new DiscoveryProfile(profile.getAccountId(), profile.getHandle(),
                profile.getDisplayName(), profile.getBio());
    }
}