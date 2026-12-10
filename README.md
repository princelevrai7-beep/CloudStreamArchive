# CloudStreamArchive

Repo d'extensions CloudStream contenant **Archive Animation** : dessins animés
du domaine public hébergés sur [Internet Archive](https://archive.org)
(collections `classic_cartoons` et `animationandcartoons`).

## Mise en place (une seule fois)

1. Crée un dépôt **public** nommé `CloudStreamArchive` sur GitHub.
2. Dans `repo.json`, remplace `princelevrai7-beep` par ton pseudo GitHub.
3. Pousse le code :
   ```bash
   cd CloudStreamArchive
   git init -b main
   git add .
   git commit -m "Premier commit"
   git remote add origin https://github.com/princelevrai7-beep/CloudStreamArchive.git
   git push -u origin main
   ```
4. Crée la branche vide `builds` (le workflow y dépose les `.cs3`) :
   ```bash
   git checkout --orphan builds
   git rm -rf .
   git commit --allow-empty -m "init builds"
   git push origin builds
   git checkout main
   ```
5. Sur GitHub : **Settings → Actions → General → Workflow permissions** →
   coche **Read and write permissions**.
6. Onglet **Actions** → workflow **Build** → **Run workflow** (ou pousse un commit).
   Au bout de ~3 min, la branche `builds` contient `ArchiveAnimation.cs3` et `plugins.json`.

## Ajouter le repo dans CloudStream

Paramètres → Extensions → **Ajouter un dépôt**, et colle :

```
https://raw.githubusercontent.com/princelevrai7-beep/CloudStreamArchive/main/repo.json
```

Puis installe **Archive Animation**.

## Comment marche le provider

| Fonction      | Appel archive.org                                   |
|---------------|-----------------------------------------------------|
| `getMainPage` | `advancedsearch.php` trié par téléchargements/date  |
| `search`      | `advancedsearch.php` limité aux collections animées |
| `load`        | `/metadata/{id}` → 1 vidéo = film, plusieurs = série |
| `loadLinks`   | URL directe `/download/{id}/{fichier}.mp4`          |

Pour publier une modification : change le code, **incrémente `version`** dans
`ArchiveAnimation/build.gradle.kts`, pousse sur `main`.

## Ajouter un autre provider

Copie le dossier `ArchiveAnimation`, renomme-le, adapte la classe. Tout dossier
contenant un `build.gradle.kts` est compilé automatiquement.

> Remarque : la plupart des éléments de ces collections sont du domaine public,
> mais vérifie le champ « licence » d'une fiche archive.org en cas de doute.
