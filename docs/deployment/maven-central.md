[Documentation Hub](../README.md) / [Deployment & Operations](README.md) / **Maven Central Publishing**

---

# Maven Central Publishing Guide

This guide documents how Kromium packages are signed, published to **Maven Central** via the **Sonatype Central Portal** under the verified `org.daviante` namespace, and consumed by downstream Gradle and Maven projects.

---

## Architecture Overview

Kromium publishes all library modules (`org.daviante.kromium:*`) directly to **Maven Central** using `com.vanniktech.maven.publish`:

- **Zero Extra Repositories for Consumers:** Downstream projects only need standard `mavenCentral()`.
- **Cryptographically Signed Artifacts:** Every JAR, `-sources.jar`, `-javadoc.jar`, and `.pom` is GPG-signed automatically during release.
- **Automated Release Pipeline:** Pushing a version tag (`v*`) builds, tests, signs, uploads, and releases to Maven Central automatically.

### Publishing Details

- **Group ID:** `org.daviante.kromium` (under verified namespace `org.daviante`)
- **Central Portal:** [central.sonatype.com](https://central.sonatype.com)
- **Workflow File:** `.github/workflows/publish-maven-central.yml`

---

## Required GitHub Repository Secrets

Configure the following secrets in `daviante-org/kromium` under **Settings → Secrets and variables → Actions**:

| Secret Name | Description |
| :--- | :--- |
| `MAVEN_CENTRAL_USERNAME` | Sonatype Central Portal User Token **Username** (Account → Generate User Token) |
| `MAVEN_CENTRAL_PASSWORD` | Sonatype Central Portal User Token **Password** |
| `SIGNING_KEY` | ASCII-armored GPG private key (`gpg --export-secret-keys --armor <KEY_ID>`) |
| `SIGNING_KEY_ID` | Last 8 characters (short ID) of your GPG signing key |
| `SIGNING_PASSWORD` | Passphrase protecting your GPG signing key |

> **Note:** Remember to publish your GPG public key to a public keyserver (`keyserver.ubuntu.com`, `keys.openpgp.org`, or `pgp.mit.edu`) so Maven Central can verify signatures:
> ```bash
> gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
> ```

---

## Automated Publishing via GitHub Actions

The workflow `.github/workflows/publish-maven-central.yml` runs automatically on:

- Git tags matching `v*` or `[0-9]+.*` (publishes the tag version to Maven Central and creates a GitHub Release)
- Manual triggers via **Actions → Publish to Maven Central → Run workflow**

### Testing Locally

You can verify the generated POMs, sources, and artifacts locally without uploading:

```bash
./gradlew publishToMavenLocal -Pversion=1.0.0.150-b21 --no-daemon
```

---

## Consuming Kromium Artifacts

### Gradle (Kotlin DSL — `build.gradle.kts`)

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("org.daviante.kromium:kromium-api:<version>")
    implementation("org.daviante.kromium:kromium-provider-jcef:<version>")

    // Add your UI toolkit integration:
    implementation("org.daviante.kromium:kromium-compose:<version>")
    // or: kromium-swing, kromium-javafx, kromium-swt, kromium-awt
}
```

### Gradle (Groovy DSL — `build.gradle`)

```groovy
repositories {
    mavenCentral()
}

dependencies {
    implementation "org.daviante.kromium:kromium-api:<version>"
    implementation "org.daviante.kromium:kromium-provider-jcef:<version>"
    implementation "org.daviante.kromium:kromium-compose:<version>"
}
```

### Apache Maven (`pom.xml`)

No `<repositories>` block is required since Maven Central is enabled by default:

```xml
<dependencies>
  <dependency>
    <groupId>org.daviante.kromium</groupId>
    <artifactId>kromium-api</artifactId>
    <version>1.0.0.150-b21</version>
  </dependency>
  <dependency>
    <groupId>org.daviante.kromium</groupId>
    <artifactId>kromium-provider-jcef</artifactId>
    <version>1.0.0.150-b21</version>
  </dependency>
</dependencies>
```

---

## Navigation

- [← Previous: Deployment & Operations](README.md)
- [Home: Documentation Hub →](../README.md)
