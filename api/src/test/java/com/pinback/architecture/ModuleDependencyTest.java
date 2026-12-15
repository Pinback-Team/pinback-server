package com.pinback.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.core.domain.PackageMatcher;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.freeze.FreezingArchRule.freeze;

@AnalyzeClasses(packages = "com.pinback", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleDependencyTest {

    private static final String DOMAIN = "com.pinback.domain..";
    private static final String APPLICATION = "com.pinback.application..";
    private static final String INFRASTRUCTURE = "com.pinback.infrastructure..";
    private static final String API = "com.pinback.api..";
    private static final PackageMatcher SPRING_DATA_DOMAIN = PackageMatcher.of("org.springframework.data.domain..");

    @ArchTest
    static final ArchRule domain_does_not_depend_on_outer_layers = freeze(
            noClasses().that().resideInAPackage(DOMAIN)
                    .should().dependOnClassesThat().resideInAnyPackage(APPLICATION, INFRASTRUCTURE, API)
                    .as("R1: domain must not depend on application, infrastructure or api"));

    @ArchTest
    static final ArchRule application_does_not_depend_on_adapters = freeze(
            noClasses().that().resideInAPackage(APPLICATION)
                    .should().dependOnClassesThat().resideInAnyPackage(INFRASTRUCTURE, API,
                            "org.springframework.data.redis..", "org.springframework.web.reactive..", "reactor.netty..")
                    .as("R2: application must not depend on infrastructure, api, Redis, WebFlux or Reactor Netty"));

    @ArchTest
    static final ArchRule api_does_not_depend_on_infrastructure = freeze(
            noClasses().that().resideInAPackage(API)
                    .should().dependOnClassesThat().resideInAPackage(INFRASTRUCTURE)
                    .as("R3: api must not depend on infrastructure"));

    @ArchTest
    static final ArchRule outgoing_ports_do_not_expose_spring_data_domain = freeze(
            classes().that().resideInAPackage("..application..port.out..").and().areInterfaces()
                    .should(notExposeSpringDataDomain())
                    .as("R4: application outgoing ports must not expose Spring Data domain types in method signatures"));

    private static ArchCondition<JavaClass> notExposeSpringDataDomain() {
        return new ArchCondition<>("not expose Spring Data domain types in method parameters or returns") {
            @Override
            public void check(JavaClass port, ConditionEvents events) {
                for (JavaMethod method : port.getAllMethods()) {
                    String signature = method.getDescription();
                    if (!method.getOwner().equals(port)) {
                        signature = port.getName() + " inherits " + signature;
                    }
                    checkSignatureType(method, signature, method.getReturnType(), "return type", events);
                    List<JavaType> parameters = method.getParameterTypes();
                    for (int i = 0; i < parameters.size(); i++) {
                        checkSignatureType(method, signature, parameters.get(i), "parameter " + (i + 1), events);
                    }
                }
            }
        };
    }

    private static void checkSignatureType(JavaMethod method, String signature, JavaType type, String position,
                                           ConditionEvents events) {
        for (JavaClass referenced : type.getAllInvolvedRawTypes()) {
            if (SPRING_DATA_DOMAIN.matches(referenced.getPackageName())) {
                String message = signature + " exposes " + referenced.getName()
                        + " in " + position + " in " + method.getSourceCodeLocation();
                events.add(SimpleConditionEvent.violated(method, message));
            }
        }
    }
}
