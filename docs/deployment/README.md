[Documentation Hub](../README.md) / **Deployment & Operations**

---

# Deployment & Operations

This section covers repository deployment, CI/CD automation, and library distribution infrastructure for Kromium.

---

## Guides in this Section

### 1. [Maven Central Publishing Guide](maven-central.md)
Complete end-to-end documentation for Kromium's binary distribution pipeline:
- **Maven Central Architecture:** Standard, immutable, zero-configuration artifact hosting under the verified `org.daviante` namespace via Sonatype Central Portal.
- **Publisher Workflow:** Gradle publication using `com.vanniktech.maven.publish` with automatic sources/javadoc JARs, POM metadata, and GPG signing.
- **GitHub Actions Automation:** Automated publishing on version tags (`v*`) via `.github/workflows/publish-maven-central.yml`.
- **Consumer Configuration:** How downstream Kotlin/Java applications consume Kromium directly from `mavenCentral()`.

---

## Navigation

- [← Previous: Core API Reference](../api/README.md)
- [Home: Documentation Hub →](../README.md)
