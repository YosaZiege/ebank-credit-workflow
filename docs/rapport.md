# Rapport académique — Projet E‑Bank

**Travail complémentaire : parcours de demande de crédit**

**Encadrant :** Pr. Mohamed YOUSSFI

## 1. Objectif

L’objectif était de prolonger le socle E‑Bank par un parcours de crédit commun à deux interfaces. Le client saisit un montant et une durée, confirme sa demande et reçoit une référence. Un conseiller accepte ou refuse la demande avec un motif. La décision et la notification doivent rester consultables par le client.

## 2. Conception et réalisation

Le [schéma d’architecture](architecture.md) montre le chemin des deux dépôts. Le service Spring Boot `credit-service` centralise la validation, la persistance et la décision. Il conserve le canal de dépôt et rattache chaque demande au sujet Keycloak du client. Le montant doit être compris entre 1 et 100 millions de dirhams, avec au plus deux décimales ; la durée va de 1 à 360 mois. Une demande passe d’**En attente** à **Acceptée** ou **Refusée**. La mise à jour porte sur les demandes encore en attente, ce qui empêche un second traitement.

Angular s’authentifie par OpenID Connect avec PKCE et transmet le jeton à l’API Gateway. Les services contrôlent eux-mêmes le rôle et, quand nécessaire, le propriétaire de la ressource. Pour Telegram, un code temporaire obtenu après connexion associe l’expéditeur au même sujet Keycloak. Le bot conserve le brouillon en mémoire et n’appelle l’outil de dépôt MCP qu’après confirmation explicite. Le tableau conseiller regroupe les deux canaux et filtre selon la date de dépôt. Le délai moyen est calculé uniquement sur les demandes décidées.

La création et la décision produisent chacune un événement. Leur écriture en outbox partage la transaction de la demande. L’envoi Kafka se fait après validation de la transaction, avec la référence comme clé. Le service de notifications peut manquer une décision pendant son arrêt et la lire en reprenant son groupe de consommation. L’identifiant unique de l’événement évite une seconde notification s’il est rejoué.

## 3. Extension : suivi Telegram

La commande `/statut CR-…` appelle l’outil `credit_status`. L’outil utilise l’association de l’expéditeur pour rechercher la référence dans ses propres demandes. La commande permet ainsi de retrouver le même état que dans Angular, sans donner accès aux demandes d’un autre client.

## 4. Vérification et limites

Le [scénario de démonstration](../README.md#scénario-de-démonstration) a réussi avec des données fictives. Il couvre la confirmation Angular, le dépôt MCP, les refus d’accès entre rôles et entre clients, le tableau de bord, la reprise des notifications et le rejeu Kafka. Deux tests Java vérifient que l’abandon ne déclenche aucun appel de dépôt et qu’une nouvelle tentative conserve l’identifiant de confirmation. Le scénario automatisé adresse le serveur MCP avec une identité Telegram fictive ; la démonstration sur Telegram nécessite un token BotFather.

Le déploiement reste celui d’un projet de cours : Keycloak en mode développement, Kafka à un nœud et bases H2 persistantes. Un brouillon Telegram ne survit pas au redémarrage du bot. La notification devient visible à l’actualisation de l’espace client, avec le délai de publication et de consommation Kafka.

## 5. Conclusion

Centraliser l’écriture dans le service crédit permet de retrouver les deux dépôts dans le même espace client et le même tableau conseiller. Keycloak distingue les droits des acteurs, et la notification Kafka reste consultable même si son consommateur était arrêté au moment de la décision.
