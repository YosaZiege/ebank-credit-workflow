# Projet E‑Bank — Demandes de crédit

Travail complémentaire de l’application E‑Bank pour le cours de Pr. Mohamed YOUSSFI. Le client dépose une demande depuis Angular ou un bot Telegram associé. Le conseiller la traite dans Angular et le client reçoit une notification de décision. L’extension permet de suivre une demande depuis Telegram.

[Sujet](Projet%20E-Bank%20-%20Suite.pdf) · [Schéma d’architecture](docs/architecture.md) · [Rapport académique](docs/rapport.md)

## Lancement local

Prérequis : Docker avec Compose v2 et Node.js 22.12+ (branche 22). Java 21 et Maven sont nécessaires uniquement pour compiler ou tester hors Docker. Utiliser `localhost` dans le navigateur pour correspondre aux origines Keycloak et Gateway.

```sh
cp .env.example .env
docker compose up -d --build
```

Le premier démarrage peut prendre quelques minutes. Vérifier `docker compose ps` et, en cas de problème, `docker compose logs keycloak credit-service gateway-service`.

Dans un deuxième terminal :

```sh
cd angular-frontend
npm ci
npm start
```

Ouvrir <http://localhost:4200/credits>. La passerelle écoute sur `localhost:9999`, Keycloak sur `localhost:8080`, et les nouveaux microservices restent sur le réseau Compose. Les anciennes pages Comptes et Assistant restent des démonstrations du socle ; elles ne font pas partie du périmètre sécurisé crédit. L’assistant historique requiert le profil `bot` et sa propre configuration OpenAI.

| Compte fictif | Mot de passe local | Rôle |
| --- | --- | --- |
| `client-demo` | `ClientDemo-2026!` | Dépôt, suivi et notifications |
| `autre-client` | `AutreDemo-2026!` | Client distinct pour les contrôles d’accès |
| `conseiller-demo` | `ConseillerDemo-2026!` | Consultation, décision et tableau de bord |

Pour arrêter : `docker compose down`. Les volumes conservent les demandes, associations, notifications, offsets et le realm. `docker compose down -v` efface **toutes les données de la démonstration**. Keycloak importe le realm au premier démarrage ; pour changer `CREDIT_BOT_SECRET` sur un environnement déjà initialisé, mettre à jour aussi le client confidentiel dans Keycloak ou réinitialiser l’environnement de démonstration. Ces paramètres sont réservés au poste local.

### Activer Telegram

1. Créer un bot dédié avec BotFather. Renseigner `TELEGRAM_BOT_TOKEN` et `TELEGRAM_BOT_USERNAME` (sans `@`) dans `.env`. Ne pas utiliser le même token pour le bot historique.
2. Lancer `docker compose --profile telegram up -d --build credit-telegram`.
3. Dans Angular, se connecter comme `client-demo`, puis cliquer sur **Générer un code**. Envoyer `/lier CODE` en message privé au bot dans les cinq minutes.
4. Envoyer `/credit`, un montant, puis une durée en mois. Envoyer la commande `/confirmer …` affichée après le récapitulatif. Le bot répond avec la référence. `/annuler` abandonne le brouillon ; `/statut CR-…` consulte une demande du compte associé.

Le service utilise OAuth 2.0 `client_credentials` pour appeler MCP et n’a besoin d’aucune clé OpenAI.

## Kafka et persistance

- Broker KRaft interne : `kafka:29092`. Topic `credit.events.v1` : trois partitions et facteur de réplication 1 en local. La clé est la référence et chaque événement porte un UUID stable.
- `credit-service` enregistre la demande ou la décision et une ligne d’outbox dans la même transaction H2. Le relais publie après le commit et efface la ligne après l’acquittement Kafka.
- `credit-notifications` écoute avec le groupe `credit-notifications-v1`, puis enregistre les décisions dans sa base H2 distincte. La clé primaire `event_id` rend le traitement idempotent.

```sh
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh \
  --bootstrap-server kafka:29092 --describe --topic credit.events.v1
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:29092 --topic credit.events.v1 --from-beginning --property print.key=true
```

## Scénario de démonstration

1. Avec `client-demo`, confirmer une demande dans Angular, puis une seconde sur Telegram. Noter les références et vérifier les canaux dans **Mes demandes**.
2. Sur Telegram, recommencer puis utiliser `/annuler` avant confirmation. Actualiser Angular : aucune demande supplémentaire.
3. Avec `conseiller-demo` dans un autre profil navigateur, retrouver les deux références. Filtrer sur la date du jour UTC puis sur une période sans dépôt.
4. Exécuter `docker compose stop credit-notifications`. Accepter ou refuser la demande Telegram avec un motif. Vérifier les compteurs, le délai moyen et le nouveau statut côté client. Une seconde décision doit être refusée.
5. Exécuter `docker compose start credit-notifications`, puis actualiser **Notifications** côté client. Le test automatisé ci-dessous republie exactement l’événement de décision et vérifie que la boîte reste sans doublon.
6. Dans le test automatisé, un autre client reçoit `404` pour la référence et un client reçoit `403` sur le tableau de bord et sur la décision. Pour l’extension, envoyer `/statut RÉFÉRENCE` avec le compte Telegram lié.

### Vérification automatisée

```sh
# Racine : tests Java du dialogue Telegram
mvn test

# Depuis angular-frontend, avec Compose et Angular démarrés :
npx playwright install --only-shell chromium
npm run test:credit:e2e
```

Le scénario Playwright effectue la connexion Keycloak, le dépôt Angular, les appels MCP avec un expéditeur Telegram fictif, les contrôles de rôles et le rejeu Kafka. Il ajoute des données fictives au jeu local. Si le secret du client confidentiel a été personnalisé, fournir `CREDIT_BOT_SECRET` au processus du test. Le transport Telegram public se démontre manuellement avec le bot configuré ci-dessus.

Captures d’exemple : [espace client](docs/screenshots/espace-client.png) · [tableau conseiller](docs/screenshots/tableau-conseiller.png). Pour les régénérer, exécuter `CREDIT_SCREENSHOTS=1 npm run test:credit:e2e` sur des données fictives.

### Dépannage

- **La connexion ne s’ouvre pas :** vérifier que <http://localhost:8080/realms/ebank/.well-known/openid-configuration> renvoie du JSON, puis recharger Angular.
- **La passerelle renvoie une erreur après la recréation d’un service :** quand `docker compose ps` indique que le service est démarré, exécuter `docker compose restart gateway-service` pour renouveler la résolution de son adresse.
- **La notification tarde à apparaître :** actualiser l’espace client et vérifier le retard de consommation avec `docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:29092 --describe --group credit-notifications-v1`.
