package io.github.akbyk.flashsale.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/** Checks the architecture rules for one service. The service extends this class in its root package. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS) // Reads the service's classes once instead of once per rule.
public abstract class ServiceArchitectureTest {

    private final String root = getClass().getPackageName();
    private final ArchitectureRules rules = new ArchitectureRules(root);
    private final JavaClasses classes = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(root);

    /** Without classes, every rule below would pass without checking anything. */
    @Test
    void findsTheClassesOfTheService() {
        assertThat(classes).isNotEmpty();
    }

    @Test
    void domainIsPlainJava() {
        rules.domainIsPlainJava().check(classes);
    }

    @Test
    void apiGoesThroughApplication() {
        rules.apiGoesThroughApplication().check(classes);
    }

    @Test
    void noFieldInjection() {
        rules.noFieldInjection().check(classes);
    }

    @Test
    void onlyRedisAdaptersUseRedis() {
        rules.onlyRedisAdaptersUseRedis().check(classes);
    }

    @Test
    void scriptsAreLoadedOnce() {
        rules.scriptsAreLoadedOnce().check(classes);
    }

    @Test
    void onlyPersistenceAdaptersUseSql() {
        rules.onlyPersistenceAdaptersUseSql().check(classes);
    }

    @Test
    void noOtherServiceIsUsed() {
        rules.noOtherServiceIsUsed().check(classes);
    }
}
