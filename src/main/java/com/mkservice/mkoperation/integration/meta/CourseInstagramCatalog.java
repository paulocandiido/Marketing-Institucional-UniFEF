package com.mkservice.mkoperation.integration.meta;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Properties;

public final class CourseInstagramCatalog {
    private static final Properties COURSES = load();

    private CourseInstagramCatalog() { }

    public static boolean matches(String username, String courseName) {
        String expected = COURSES.getProperty(username);
        return expected != null && courseName != null && courseKey(expected).equals(courseKey(courseName));
    }

    private static String courseKey(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static Properties load() {
        var stream = CourseInstagramCatalog.class.getResourceAsStream("/unifef-course-instagram.properties");
        if (stream == null) { throw new IllegalStateException("Catálogo dos perfis de curso ausente."); }
        var courses = new Properties();
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            courses.load(reader);
        } catch (IOException error) {
            throw new IllegalStateException("Falha ao ler o catálogo dos perfis de curso.", error);
        }
        return courses;
    }
}
