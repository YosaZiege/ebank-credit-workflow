# Architecture E‑Bank — Crédit

```mermaid
flowchart LR
    C[Client] --> A[Angular]
    D[Conseiller] --> A
    A <-->|OIDC : code + PKCE| I[Keycloak]
    A -->|Dépôt confirmé, demandes, décision, tableau de bord| G[API Gateway]
    G -->|REST + JWT| S[Service crédit]
    A -->|Code temporaire généré après connexion| C
    C -->|Conversation privée : association et confirmation| T[Telegram]
    T -->|Mises à jour du Bot API| B[Bot crédit]
    B -->|Client credentials| I
    B -->|MCP + JWT : lien, dépôt, statut| S
    S -->|Demandes, liens et outbox| DB[(H2 crédit)]
    S -->|Après commit : CREATED / DECIDED, clé = référence| K[(Kafka)]
    K -->|DECIDED| N[Service notifications]
    N -->|Insertion unique par eventId| NB[(H2 notifications)]
    G -->|REST + JWT : notifications du client| N
    S -.->|Clés JWKS et contrôle de rôles| I
    N -.->|Clés JWKS et contrôle de rôles| I
```

## Contrats principaux

| Interface | Usage | Autorisation |
| --- | --- | --- |
| `POST /api/credit/client/requests` | Montant + durée ; retourne une demande `PENDING` | `client` |
| `GET /api/credit/client/requests[/{reference}]` | Historique ou détail personnel | `client` + même `sub` |
| `POST /api/credit/client/telegram-link` | Délivre un code à usage unique, valable cinq minutes | `client` |
| `GET /api/credit/advisor/requests` et `/dashboard` | File et indicateurs ; `from` inclus, `until` exclu | `advisor` |
| `POST /api/credit/advisor/requests/{reference}/decision` | `ACCEPTED` ou `REFUSED` avec motif | `advisor` |
| `GET /api/notifications` | Décisions notifiées au client | `client` + même `sub` |
| `POST /mcp` | `link_telegram`, `submit_credit`, `credit_status` | `credit-bot`, réseau interne |

Les services ne déduisent pas l’identité d’un champ transmis par Angular. Pour Telegram, le bot utilise l’identifiant de l’expéditeur fourni par Telegram. Le service crédit résout cet identifiant vers le `sub` lié ; les outils ne prennent pas de `sub` en argument. Les comptes bancaires historiques et Eureka ne participent pas à ce contrat.
