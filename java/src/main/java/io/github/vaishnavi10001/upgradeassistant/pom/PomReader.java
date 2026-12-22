package io.github.vaishnavi10001.upgradeassistant.pom;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/** Turns untrusted POM XML into a {@link RawPom}, with DTDs and external entities disabled. */
@Component
class PomReader {

    /** @param name shown in error messages */
    RawPom read(byte[] xml, String name) {
        Element project = parse(xml, name);
        if (!"project".equals(project.getLocalName())) {
            throw new PomException(name + " is not a Maven POM: its root element is <"
                    + project.getLocalName() + ">, not <project>");
        }
        String artifactId = text(project, "artifactId", name);
        if (artifactId == null) {
            throw new PomException(name + " is not a valid Maven POM: <artifactId> is missing");
        }
        return new RawPom(
                text(project, "groupId", name),
                artifactId,
                text(project, "version", name),
                parent(project, name),
                properties(project, name),
                dependencies(project, name),
                dependencies(child(project, "dependencyManagement", name), name),
                items(project, "modules", "module", name).stream().map(PomReader::trimmed).toList(),
                items(project, "profiles", "profile", name).stream().map(p -> profileId(p, name)).toList());
    }

    private static Element parse(byte[] xml, String name) {
        try {
            return secureBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
        } catch (SAXParseException e) {
            throw new PomException(
                    name + " could not be read as XML (line " + e.getLineNumber() + "): " + e.getMessage(), e);
        } catch (SAXException | IOException e) {
            throw new PomException(name + " could not be read as XML: " + e.getMessage(), e);
        }
    }

    private static DocumentBuilder secureBuilder() {
        // The JDK's own parser, so a library on the classpath cannot replace it.
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        try {
            factory.setNamespaceAware(true);
            // POMs never need a DOCTYPE. Refusing it blocks DTDs and every kind of custom entity.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            // Backups, in case the line above is ever removed.
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setAttribute("jdk.xml.maxElementDepth", "100");
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new ThrowingErrorHandler());
            return builder;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("The XML parser does not support the required security settings", e);
        }
    }

    private static RawPom.Parent parent(Element project, String name) {
        Element parent = child(project, "parent", name);
        if (parent == null) {
            return null;
        }
        Element relativePath = child(parent, "relativePath", name);
        return new RawPom.Parent(
                text(parent, "groupId", name),
                text(parent, "artifactId", name),
                text(parent, "version", name),
                relativePath == null ? null : trimmed(relativePath));
    }

    private static Map<String, String> properties(Element project, String name) {
        Map<String, String> properties = new LinkedHashMap<>();
        Element parent = child(project, "properties", name);
        if (parent != null) {
            children(parent).forEach(p -> properties.put(p.getLocalName(), trimmed(p)));
        }
        return properties;
    }

    private static List<RawPom.Entry> dependencies(Element parent, String name) {
        return items(parent, "dependencies", "dependency", name).stream()
                .map(d -> new RawPom.Entry(
                        required(d, "groupId", name),
                        required(d, "artifactId", name),
                        text(d, "version", name),
                        text(d, "type", name),
                        text(d, "classifier", name),
                        text(d, "scope", name)))
                .toList();
    }

    private static String profileId(Element profile, String name) {
        String id = text(profile, "id", name);
        return id == null ? "default" : id;
    }

    private static List<Element> items(Element parent, String listTag, String itemTag, String name) {
        Element list = parent == null ? null : child(parent, listTag, name);
        return list == null
                ? List.of()
                : children(list).stream().filter(e -> itemTag.equals(e.getLocalName())).toList();
    }

    private static String required(Element parent, String tag, String name) {
        String value = text(parent, tag, name);
        if (value == null) {
            throw new PomException(name + " is not a valid Maven POM: a dependency has no <" + tag + ">");
        }
        return value;
    }

    /** The element's text, or null if it is absent or blank. */
    private static String text(Element parent, String tag, String name) {
        Element element = child(parent, tag, name);
        return element == null || trimmed(element).isEmpty() ? null : trimmed(element);
    }

    private static Element child(Element parent, String tag, String name) {
        List<Element> matches = children(parent).stream().filter(e -> tag.equals(e.getLocalName())).toList();
        if (matches.size() > 1) {
            throw new PomException(name + " is not a valid Maven POM: <" + tag + "> appears more than once in <"
                    + parent.getLocalName() + ">");
        }
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private static List<Element> children(Element parent) {
        List<Element> children = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                children.add(element);
            }
        }
        return children;
    }

    private static String trimmed(Element element) {
        return element.getTextContent().trim();
    }

    /** Replaces the default handler, which prints to standard error. */
    private static final class ThrowingErrorHandler implements ErrorHandler {
        @Override
        public void warning(SAXParseException e) {
            // Warnings do not affect the parsed result.
        }

        @Override
        public void error(SAXParseException e) throws SAXException {
            throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
            throw e;
        }
    }
}
