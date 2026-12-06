package com.github.copprhq.vega.application;

import com.github.copprhq.vega.DependencyInjection;
import com.github.copprhq.vega.command.CommandHandler;
import com.github.copprhq.vega.component.Component;
import com.github.copprhq.vega.configuration.Configuration;
import com.github.copprhq.vega.configuration.ConfigurationProcessor;
import com.github.copprhq.vega.configuration.DefaultConfiguration;
import com.github.copprhq.vega.repository.Repository;
import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import io.github.classgraph.ClassInfoList;
import io.github.classgraph.ScanResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public class ApplicationFactory {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationFactory.class);

    private ApplicationFactory() {
    }

    public static VegaApplication create() {
        LOGGER.info("Creating Vega application...");

        try (ScanResult scanResult = new ClassGraph().enableClassInfo().enableAnnotationInfo()
                .scan()) {
            ClassInfoList applications = scanResult.getSubclasses(VegaApplication.class);

            if (applications.isEmpty()) {
                throw new IllegalStateException("No VegaApplication subclass found.");
            }
            if (applications.size() > 1) {
                throw new IllegalStateException("Multiple VegaApplication subclasses found: "
                        + applications.getNames());
            }

            Class<?> applicationClass = applications.getFirst().loadClass();
            String applicationPackage = applicationClass.getPackageName();

            ApplicationContext context = new ApplicationContext();
            ConfigurationProcessor configurationProcessor = new ConfigurationProcessor(context);
            configurationProcessor.process(DefaultConfiguration.class);

            ClassInfoList candidates = scanResult.getClassesImplementing(Repository.class)
                    .union(scanResult.getClassesImplementing(CommandHandler.class))
                    .union(scanResult.getClassesWithAnnotation(Component.class.getName()))
                    .union(scanResult.getClassesWithAnnotation(
                            DependencyInjection.class.getName()))
                    .union(scanResult.getClassesWithAnnotation(Configuration.class));

            for (ClassInfo info : candidates) {
                if (!info.getPackageName().startsWith(applicationPackage)) {
                    continue;
                }

                Class<?> candidate = info.loadClass();

                if (candidate.isAnnotationPresent(DependencyInjection.Ignore.class)) {
                    continue;
                }

                if (candidate.isAnnotationPresent(Configuration.class)) {
                    configurationProcessor.process(candidate);
                    continue;
                }

                context.addBean(candidate, context.getBean(candidate));
            }

            VegaApplication application =
                    (VegaApplication) context.createBean(applicationClass);

            Field field = VegaApplication.class
                    .getDeclaredField("applicationContext");

            field.setAccessible(true);
            field.set(application, context);

            if (application.getClass().isAnnotationPresent(EnableInitializer.class)) {
                for (Method method : application.getClass().getDeclaredMethods()) {
                    if (method.isAnnotationPresent(Initializer.class)) {
                        method.invoke(application);
                    }
                }
            }

            return application;
        } catch (Throwable throwable) {
            throw new ApplicationCreationException(throwable);
        }
    }
}
