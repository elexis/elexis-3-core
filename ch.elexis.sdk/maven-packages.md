# Maven Packages

In order to re-use Elexis bundles in Non-Tycho Maven projects, and allow for different technologies (like alternate CDI or Persistence implementations)
to be used, a "clean non-eclipse biased stack" is made available.

These maven packages are available via https://github.com/orgs/elexis/packages
and as a static maven repository that requires no credentials, via
`https://download.elexis.info/elexis/<branch>/maven/elexis-3-core/`, e.g.:

```xml
<repository>
	<id>elexis.maven</id>
	<url>https://download.elexis.info/elexis/master/maven/elexis-3-core</url>
	<snapshots><enabled>true</enabled></snapshots>
</repository>
```

The static repository keeps the latest plus the 5 previous timestamped
SNAPSHOT builds per version (pruned by `.github/workflows/prune-maven-repo.py`
before upload). Use `-U` to make maven pick up new SNAPSHOT builds.

## State of available packages

`elexis-3-core`

* `ch.elexis.core.l10n`
* `ch.rgw.utility` 
* `ch.elexis.core`
* `ch.elexis.core.cdi` (portable dependency injection)
* `ch.elexis.core.findings`
* `ch.elexis.core.findings.util` (FHIR transformers, CDI-ready via `@Dependent` + jandex)
* `ch.elexis.core.documents` (1 quarkus biased dependency)
* `ch.elexis.core.hl7.v2x`
* `ch.elexis.core.importer.div`
* `ch.elexis.core.mail`
* `ch.elexis.core.spotlight`
* `ch.elexis.core.webdav`
* `ch.elexis.core.tasks.model`
* `ch.elexis.core.text.docx`
* `ch.elexis.core.jpa.entities` (hibernate flavor for maven consumers, built from the bundle's `pom-maven.xml`; the p2 site carries the eclipselink-flavored `pom.xml` build)
* `ch.elexis.core.jpa.model` (provider-independent JPA model)


`elexis-3-base`

* `ch.elexis.omnivore` -> problem with pom.xml included ch.elexis.core dependencies - will break build
* `ch.elexis.global_inbox.core` -> no additional dependencies added
* `ch.elexis.base.solr`


`medelexis-3` https://gitlab.medelexis.ch/medelexis/medelexis-3/-/packages/

* `at.medevit.elexis.agenda.reminder` 
* `at.medevit.elexis.pdfocrmetadata.model`
* `at.medevit.elexis.pdfocrmetadata`

* WIP

### Required changes

* Adding manual `pom.xml` per project
* Modify target `<pomDependencies>` to [wrapAsBundle](https://tycho.eclipseprojects.io/doc/3.0.4/target-platform-configuration/target-platform-configuration-mojo.html#pomDependencies "title")
* Switch from Holders, resp. OsgiServiceUtil to PortableServiceLoader
* Add additional annotations on Osgi services
* If `@Component(immediate = true)` then you have to use `@Singleton`

## TODO

* `ch.elexis.core.hl7.v2x` do not include lib folder into package, moving to target failed
* * `ch.elexis.core.text.docx` reduce libraries in lib folder
* Create GitHub Action to build/deploy all packages -> done, see `.github/workflows/deploy-maven-repo.yaml` (static repo) and `deploy-maven.yaml` (GitHub Packages)


## Build and publish

Two manual workflows exist (both `workflow_dispatch` only, self-hosted runner):

* `.github/workflows/deploy-maven-repo.yaml` builds the bundles listed in its
  `MODULES` variable and publishes them as a static maven repository to
  `download.elexis.info/elexis/<branch>/maven/elexis-3-core/` (rsync without
  `--delete`, no credentials needed by consumers). SNAPSHOT builds are pruned
  to the latest plus 5 previous ones per version before upload.
* `.github/workflows/deploy-maven.yaml` deploys to GitHub Packages
  (`https://maven.pkg.github.com/elexis/packages`, consumers need a PAT with
  `read:packages`). Kept during the transition.

The maven bundles are NOT being built and published on each build run.



# Re-Use of Eclipse-biased components with different implementations


## Dependency Injection

In order to use Eclipselink and CDI we attach both annotations to the resp. classes.


## Persistence


# Helpers


### OS X replace holders with PortableServiceLoader
```
find . -type f -name "*.java" -exec sed -i '' 's/CoreModelServiceHolder\.get()/PortableServiceLoader.getCoreModelService()/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/ConfigServiceHolder/PortableServiceLoader.get(IConfigService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/VirtualFilesystemServiceHolder\.get()/PortableServiceLoader.get(IVirtualFilesystemService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/CodeElementServiceHolder\.get()/PortableServiceLoader.get(ICodeElementService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/ContextServiceHolder\.get()/PortableServiceLoader.get(IContextService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/LabServiceHolder\.get()/PortableServiceLoader.get(ILabService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/CoverageServiceHolder\.get()/PortableServiceLoader.get(ICoverageService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/ConfigServiceHolder\.get()/PortableServiceLoader.get(IConfigService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/MessageServiceHolder\.get()/PortableServiceLoader.get(IMessageService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/BillingServiceHolder\.get()/PortableServiceLoader.get(IBillingService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/EncounterServiceHolder\.get()/PortableServiceLoader.get(IEncounterService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/LocalLockServiceHolder\.get()/PortableServiceLoader.get(ILocalLockService.class)/g' {} +
find . -type f -name "*.java" -exec sed -i '' 's/StoreToStringServiceHolder\.get()/PortableServiceLoader.get(IStoreToStringService.class)/g' {} +
``