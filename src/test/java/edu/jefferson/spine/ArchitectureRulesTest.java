package edu.jefferson.spine;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Automated ArchUnit guardrails enforcing JSpecify null-safety conventions and healthcare security
 * boundaries documented in {@code AGENTS.md}.
 */
class ArchitectureRulesTest {

    private static final String BASE_PACKAGE = "edu.jefferson.spine";

    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE_PACKAGE);

    @Test
    void everyProductionPackageIsNullMarked() {
        Set<String> packages = PRODUCTION_CLASSES.stream()
                .map(JavaClass::getPackageName)
                .filter(pkg -> pkg.startsWith(BASE_PACKAGE))
                .collect(Collectors.toSet());

        assertThat(packages).isNotEmpty();
        for (String pkgName : packages) {
            Package pkg = PRODUCTION_CLASSES.getDefaultPackage().getClassesInPackageTree().stream()
                    .filter(c -> c.getPackageName().equals(pkgName))
                    .findFirst()
                    .map(c -> {
                        try {
                            return Class.forName(pkgName + ".package-info").getPackage();
                        } catch (ClassNotFoundException e) {
                            return null;
                        }
                    })
                    .orElse(null);

            assertThat(pkg)
                    .as("Package %s must define package-info.java", pkgName)
                    .isNotNull();
            assertThat(pkg.isAnnotationPresent(NullMarked.class))
                    .as("Package %s must be annotated with @org.jspecify.annotations.NullMarked", pkgName)
                    .isTrue();
        }
    }

    @Test
    void onlyJSpecifyNullableIsAllowed() {
        JavaClasses allClasses = new ClassFileImporter().importPackages(BASE_PACKAGE);
        noClasses()
                .should()
                .dependOnClassesThat()
                .haveNameMatching(
                        "javax\\.annotation\\.Nullable|jakarta\\.annotation\\.Nullable|org\\.jetbrains\\.annotations\\.Nullable")
                .check(allClasses);
    }

    @Test
    void controllersNeverUseHapiGenericClientDirectly() {
        noClasses()
                .that()
                .areAnnotatedWith(Controller.class)
                .or()
                .areAnnotatedWith(RestController.class)
                .or()
                .resideInAPackage("..web..")
                .should()
                .dependOnClassesThat()
                .areAssignableTo(IGenericClient.class)
                .allowEmptyShould(true)
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void domainPackagesDoNotDependOnWebOrPresentationFormatting() {
        noClasses()
                .that()
                .resideInAnyPackage("..outpatient..", "..physicaltherapy..", "..painmanagement..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("..web..")
                .orShould()
                .dependOnClassesThat()
                .haveFullyQualifiedName("edu.jefferson.spine.config.MyChartProperties")
                .orShould()
                .dependOnClassesThat()
                .haveFullyQualifiedName("java.net.URLEncoder")
                .orShould()
                .dependOnClassesThat()
                .haveFullyQualifiedName("java.time.format.DateTimeFormatter")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void patientControllersNeverAcceptClientSuppliedPatientId() {
        for (JavaClass clazz : PRODUCTION_CLASSES) {
            if (!isPatientController(clazz)) {
                continue;
            }
            for (JavaMethod method : clazz.getMethods()) {
                for (JavaParameter param : method.getParameters()) {
                    if (param.isAnnotatedWith(PathVariable.class)) {
                        PathVariable pv = param.getAnnotationOfType(PathVariable.class);
                        String name = pv.value().isEmpty() ? pv.name() : pv.value();
                        assertThat(name)
                                .as(
                                        "Patient controller %s.%s must not accept patientId path variable",
                                        clazz.getSimpleName(), method.getName())
                                .isNotEqualToIgnoringCase("patientId");
                    }
                    if (param.isAnnotatedWith(RequestParam.class)) {
                        RequestParam rp = param.getAnnotationOfType(RequestParam.class);
                        String name = rp.value().isEmpty() ? rp.name() : rp.value();
                        assertThat(name)
                                .as(
                                        "Patient controller %s.%s must not accept patientId request parameter",
                                        clazz.getSimpleName(), method.getName())
                                .isNotEqualToIgnoringCase("patientId");
                    }
                }
            }
        }
    }

    private static boolean isPatientController(JavaClass clazz) {
        if (!clazz.isAnnotatedWith(Controller.class) && !clazz.isAnnotatedWith(RestController.class)) {
            return false;
        }
        if (clazz.isAnnotatedWith(RequestMapping.class)) {
            RequestMapping rm = clazz.getAnnotationOfType(RequestMapping.class);
            for (String path : rm.value()) {
                if (path.startsWith("/patient")) {
                    return true;
                }
            }
            for (String path : rm.path()) {
                if (path.startsWith("/patient")) {
                    return true;
                }
            }
        }
        return false;
    }
}
