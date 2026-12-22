package com.leviberga.bafafa.identity.infra;

import com.leviberga.bafafa.SeedTokenIssuer;
import com.leviberga.bafafa.identity.application.TokenIssuer;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("seed")
class SeedTokenIssuerAdapter implements SeedTokenIssuer {
    private final TokenIssuer tokens;

    SeedTokenIssuerAdapter(TokenIssuer tokens) {
        this.tokens = tokens;
    }

    @Override
    public String issue(UUID accountId) {
        return tokens.issueAccessToken(accountId).value();
    }
}
