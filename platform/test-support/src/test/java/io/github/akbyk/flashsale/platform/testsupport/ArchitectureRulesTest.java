package io.github.akbyk.flashsale.platform.testsupport;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Runs each rule against the small example service in {@code ..flashsale.sample}. Classes named {@code Bad*} break
 * exactly one rule, all others follow the rules.
 */
class ArchitectureRulesTest {

    private static final String SAMPLE = "io.github.akbyk.flashsale.sample";
    private static final JavaClasses CLASSES = new ClassFileImporter().importPackages(SAMPLE);

    private final ArchitectureRules rules = new ArchitectureRules(SAMPLE);

    @Test
    void domainIsPlainJava() {
        assertThat(offenders(rules.domainIsPlainJava()))
                .containsExactlyInAnyOrder("BadUsesSpring", "BadUsesAdapter", "BadUsesApi");
    }

    @Test
    void apiGoesThroughApplication() {
        assertThat(offenders(rules.apiGoesThroughApplication())).containsExactly("BadController");
    }

    @Test
    void noFieldInjection() {
        assertThat(offenders(rules.noFieldInjection())).containsExactly("BadFieldInjection");
    }

    @Test
    void onlyRedisAdaptersUseRedis() {
        assertThat(offenders(rules.onlyRedisAdaptersUseRedis())).containsExactly("BadUsesRedis");
    }

    @Test
    void scriptsAreLoadedOnce() {
        assertThat(offenders(rules.scriptsAreLoadedOnce())).containsExactly("BadScriptFromFile");
    }

    @Test
    void onlyPersistenceAdaptersUseSql() {
        assertThat(offenders(rules.onlyPersistenceAdaptersUseSql())).containsExactly("BadUsesSql");
    }

    @Test
    void noOtherServiceIsUsed() {
        assertThat(offenders(rules.noOtherServiceIsUsed())).containsExactly("BadUsesOtherService");
    }

    /** Checks the classes one by one, which gives the exact set of classes that break the rule. */
    private static List<String> offenders(ArchRule rule) {
        return CLASSES.stream()
                .filter(type -> rule.evaluate(CLASSES.that(describe("are " + type.getName(), type::equals)))
                        .hasViolation())
                .map(JavaClass::getSimpleName)
                .toList();
    }
}
