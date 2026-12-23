package io.github.akbyk.flashsale.platform.testsupport;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

/**
 * The rules from docs/design.md §14.4, for the service whose root package is given.
 *
 * <p>ArchUnit fails a rule that finds no classes to check. That is switched off here, because a service only gets a
 * layer when it needs one. ArchitectureRulesTest proves instead that each rule can fail.
 */
record ArchitectureRules(String root) {

    private static final String PROJECT = "io.github.akbyk.flashsale";

    ArchRule domainIsPlainJava() {
        return noClasses()
                .that()
                .resideInAPackage(root + ".domain..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.springframework..", root + ".infrastructure..", root + ".api..")
                .because("business rules must be testable and readable without a framework")
                .allowEmptyShould(true);
    }

    ArchRule apiGoesThroughApplication() {
        return noClasses()
                .that()
                .resideInAPackage(root + ".api..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage(root + ".infrastructure..")
                .because("controllers call use cases, not adapters")
                .allowEmptyShould(true);
    }

    ArchRule noFieldInjection() {
        return GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.allowEmptyShould(true);
    }

    ArchRule onlyRedisAdaptersUseRedis() {
        return noClasses()
                .that()
                .resideOutsideOfPackage(root + ".infrastructure.redis..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.springframework.data.redis..", "io.lettuce..")
                .because("stock and queue changes must go through the reviewed Lua scripts")
                .allowEmptyShould(true);
    }

    /** The parameter types are given as names, because not every service has Spring's Redis library. */
    ArchRule scriptsAreLoadedOnce() {
        return noClasses()
                .should()
                .callMethod(
                        "org.springframework.data.redis.core.script.RedisScript",
                        "of",
                        "org.springframework.core.io.Resource")
                .orShould()
                .callMethod(
                        "org.springframework.data.redis.core.script.RedisScript",
                        "of",
                        "org.springframework.core.io.Resource",
                        "java.lang.Class")
                .because("such a script checks its file under a lock on every call, and all requests queue up there")
                .allowEmptyShould(true);
    }

    ArchRule onlyPersistenceAdaptersUseSql() {
        return noClasses()
                .that()
                .resideOutsideOfPackage(root + ".infrastructure.persistence..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "java.sql..",
                        "javax.sql..",
                        "org.springframework.jdbc..",
                        "org.springframework.data.jdbc..",
                        "org.springframework.data.relational..")
                .because("SQL with locking and constraints must be easy to find")
                .allowEmptyShould(true);
    }

    ArchRule noOtherServiceIsUsed() {
        return noClasses()
                .should()
                .dependOnClassesThat(resideInAPackage(PROJECT + "..")
                        .and(resideOutsideOfPackages(root + "..", PROJECT + ".platform..")))
                .because("services talk through APIs and events, never through shared classes")
                .allowEmptyShould(true);
    }
}
