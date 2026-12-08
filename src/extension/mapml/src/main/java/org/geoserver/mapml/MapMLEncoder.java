/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import jakarta.xml.bind.Unmarshaller;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import javax.xml.namespace.NamespaceContext;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import org.geoserver.mapml.xml.HeadContent;
import org.geoserver.mapml.xml.Mapml;
import org.geoserver.platform.ServiceException;

/** Encodes a MapML object onto an output stream */
public class MapMLEncoder {
    static final String LAYER_ELEMENT = "map-layer";

    private final JAXBContext context;

    /**
     * Constructor
     *
     * @throws JAXBException if there is a problem creating the JAXBContext
     */
    public MapMLEncoder() throws JAXBException {
        // this creation is expensive, do it once and cache it
        context = JAXBContext.newInstance(Mapml.class);
    }

    /**
     * Create a Marshaller
     *
     * @return Marshaller
     * @throws JAXBException if there is a problem creating the Marshaller
     */
    private Marshaller createMarshaller() throws JAXBException {
        Marshaller m = context.createMarshaller();
        m.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
        m.setProperty(Marshaller.JAXB_FRAGMENT, true);
        return m;
    }

    /**
     * Use Marshaller to encode MapML object onto an output stream
     *
     * @param mapml MapML object
     * @param output OutputStream
     */
    public void encode(Mapml mapml, OutputStream output) {
        encode(mapml, output, false);
    }

    /**
     * Use Marshaller to encode MapML object onto an output stream with optional pretty-printing
     *
     * @param mapml MapML object
     * @param output OutputStream
     * @param prettyPrint true to enable pretty-printing with 2-space indents, false for dense markup
     */
    public void encode(Mapml mapml, OutputStream output, boolean prettyPrint) {
        try {
            XMLOutputFactory factory = XMLOutputFactory.newInstance();
            Wrapper wrapper = new Wrapper(factory.createXMLStreamWriter(output));
            wrapper.setIndenting(prettyPrint);
            createMarshaller().marshal(mapml, wrapper);
            wrapper.flush();
        } catch (JAXBException | XMLStreamException e) {
            throw new ServiceException(e);
        }
    }

    /**
     * Encode a MapML document as an HTML {@code <map-layer>} element containing the document's content, e.g. to inline
     * it in an HTML page. Its map-head and map-body content become the layer's children; its map-base, and its charset
     * and http-equiv map-metas, which don't apply to a map-layer, are removed from the document. As in
     * {@link #encode(Mapml, OutputStream, boolean)}, every element has an end tag, as the HTML parser requires of
     * custom elements.
     *
     * @param mapml MapML object
     * @param attributes the map-layer's attributes, in order
     * @param prettyPrint true to enable pretty-printing with 2-space indents, false for dense markup
     * @return the map-layer element markup
     */
    public String encodeAsLayer(Mapml mapml, Map<String, String> attributes, boolean prettyPrint) {
        HeadContent head = mapml.getHead();
        if (head != null) {
            head.setBase(null);
            head.getMetas().removeIf(m -> m.getCharset() != null || m.getHttpEquiv() != null);
        }
        try {
            StringWriter output = new StringWriter();
            XMLOutputFactory factory = XMLOutputFactory.newInstance();
            Wrapper wrapper = new Wrapper(factory.createXMLStreamWriter(output));
            wrapper.setIndenting(prettyPrint);
            wrapper.setLayer(LAYER_ELEMENT, attributes);
            createMarshaller().marshal(mapml, wrapper);
            wrapper.flush();
            return output.toString();
        } catch (JAXBException | XMLStreamException e) {
            throw new ServiceException(e);
        }
    }

    /**
     * Use Unmarshaller to decode MapML object from a Reader
     *
     * @param reader Reader
     * @return MapML object
     */
    public Mapml decode(Reader reader) {
        try {
            Unmarshaller unmarshaller = context.createUnmarshaller();
            unmarshaller.setEventHandler(new jakarta.xml.bind.helpers.DefaultValidationEventHandler());
            return (Mapml) unmarshaller.unmarshal(reader);
        } catch (JAXBException e) {
            throw new ServiceException(e);
        }
    }

    /** Wrapper class to provide control over namespace prefixing even if XML implementation classes are regenerated */
    static class Wrapper implements XMLStreamWriter {

        private final XMLStreamWriter writer;
        private static final String NS_PREFIX = "";
        public static final String MAPML_INDENT_PROPERTY = "mapml.indent";
        private static final String INDENT = "  ";

        private boolean indenting = false;
        private int depth = 0;
        private boolean needsIndent = false;
        private boolean lastWasStartElement = false;

        /** In layer mode, the name the root element is written with, else null */
        private String layerName;

        private Map<String, String> layerAttributes = Collections.emptyMap();
        /** In layer mode, for each open element, whether its tags are written */
        private final Deque<Boolean> written = new ArrayDeque<>();
        /** Whether the attributes and namespaces being written are the (replaced) root's */
        private boolean skipAttributes = false;

        private static final Set<String> UNWRAPPED = Set.of("map-head", "map-body");

        /**
         * Constructor
         *
         * @param writer XMLStreamWriter
         */
        Wrapper(XMLStreamWriter writer) {
            this.writer = writer;
        }

        /**
         * Switch to layer mode: write the root element as {@code name}, with {@code attributes} instead of its own, and
         * the map-head and map-body content as its children.
         */
        void setLayer(String name, Map<String, String> attributes) {
            this.layerName = name;
            this.layerAttributes = attributes;
        }

        /**
         * In layer mode, start an element: the root is written as the layer, and map-head and map-body aren't written.
         *
         * @return true if the element was handled here, false if it's to be written as usual
         */
        private boolean startLayerElement(String localName) throws XMLStreamException {
            if (layerName == null) return false;
            skipAttributes = false;
            if (written.isEmpty()) {
                written.push(true);
                writeIndent();
                writer.writeStartElement(layerName);
                for (Map.Entry<String, String> attribute : layerAttributes.entrySet()) {
                    writer.writeAttribute(attribute.getKey(), attribute.getValue());
                }
                skipAttributes = true;
                depth++;
                needsIndent = true;
                lastWasStartElement = true;
                return true;
            }
            boolean unwrapped = written.size() == 1 && UNWRAPPED.contains(localName);
            written.push(!unwrapped);
            return unwrapped;
        }

        /** Writes indentation if pretty-printing is enabled */
        private void writeIndent() throws XMLStreamException {
            if (indenting && needsIndent) {
                writer.writeCharacters("\n");
                for (int i = 0; i < depth; i++) {
                    writer.writeCharacters(INDENT);
                }
                needsIndent = false;
            }
        }

        @Override
        public void writeStartElement(String localName) throws XMLStreamException {
            if (startLayerElement(localName)) return;
            writeIndent();
            writer.writeStartElement(localName);
            depth++;
            needsIndent = true;
            lastWasStartElement = true;
        }

        @Override
        public void writeStartElement(String namespaceURI, String localName) throws XMLStreamException {
            if (startLayerElement(localName)) return;
            writeIndent();
            writer.writeStartElement(namespaceURI, localName);
            depth++;
            needsIndent = true;
            lastWasStartElement = true;
        }

        @Override
        public void writeStartElement(String prefix, String localName, String namespaceURI) throws XMLStreamException {
            if (startLayerElement(localName)) return;
            writeIndent();
            writer.writeStartElement(NS_PREFIX, localName, namespaceURI);
            depth++;
            needsIndent = true;
            lastWasStartElement = true;
        }

        @Override
        public void writeEmptyElement(String namespaceURI, String localName) throws XMLStreamException {
            // Force HTML-compatible empty elements with explicit end tags
            skipAttributes = false;
            writeIndent();
            writer.writeStartElement(namespaceURI, localName);
            writer.writeEndElement();
            needsIndent = true;
        }

        @Override
        public void writeEmptyElement(String prefix, String localName, String namespaceURI) throws XMLStreamException {
            // Force HTML-compatible empty elements with explicit end tags
            skipAttributes = false;
            writeIndent();
            writer.writeStartElement(NS_PREFIX, localName, namespaceURI);
            writer.writeEndElement();
            needsIndent = true;
        }

        @Override
        public void writeEmptyElement(String localName) throws XMLStreamException {
            // Force HTML-compatible empty elements with explicit end tags
            skipAttributes = false;
            writeIndent();
            writer.writeStartElement(localName);
            writer.writeEndElement();
            needsIndent = true;
        }

        @Override
        public void writeEndElement() throws XMLStreamException {
            if (layerName != null && !written.pop()) return;
            depth--;
            // For empty elements (start immediately followed by end), keep on same line
            if (needsIndent && !lastWasStartElement) {
                writeIndent();
            } else if (lastWasStartElement) {
                // Note: empty string typically doesn't add content but signals "non-empty" to writer
                writer.writeCharacters("");
            }
            writer.writeEndElement();

            // Add two newlines after the root closing tag
            if (depth == 0 && indenting) {
                writer.writeCharacters("\n\n");
            }

            needsIndent = true;
            lastWasStartElement = false;
        }

        @Override
        public void writeEndDocument() throws XMLStreamException {
            writer.writeEndDocument();
        }

        @Override
        public void close() throws XMLStreamException {
            writer.close();
        }

        @Override
        public void flush() throws XMLStreamException {
            writer.flush();
        }

        @Override
        public void writeAttribute(String localName, String value) throws XMLStreamException {
            if (skipAttributes) return;
            writer.writeAttribute(localName, value);
        }

        @Override
        public void writeAttribute(String prefix, String namespaceURI, String localName, String value)
                throws XMLStreamException {
            if (skipAttributes) return;
            writer.writeAttribute(prefix, namespaceURI, localName, value);
        }

        @Override
        public void writeAttribute(String namespaceURI, String localName, String value) throws XMLStreamException {
            if (skipAttributes) return;
            writer.writeAttribute(namespaceURI, localName, value);
        }

        @Override
        public void writeNamespace(String prefix, String namespaceURI) throws XMLStreamException {
            if (skipAttributes) return;
            writer.writeNamespace(NS_PREFIX, namespaceURI);
        }

        @Override
        public void writeDefaultNamespace(String namespaceURI) throws XMLStreamException {
            if (skipAttributes) return;
            writer.writeDefaultNamespace(namespaceURI);
        }

        @Override
        public void writeComment(String data) throws XMLStreamException {
            writeIndent();
            writer.writeComment(data);
            needsIndent = true;
        }

        @Override
        public void writeProcessingInstruction(String target) throws XMLStreamException {
            writer.writeProcessingInstruction(target);
        }

        @Override
        public void writeProcessingInstruction(String target, String data) throws XMLStreamException {
            writer.writeProcessingInstruction(target, data);
        }

        @Override
        public void writeCData(String data) throws XMLStreamException {
            writer.writeCData(data);
        }

        @Override
        public void writeDTD(String dtd) throws XMLStreamException {
            writer.writeDTD(dtd);
        }

        @Override
        public void writeEntityRef(String name) throws XMLStreamException {
            writer.writeEntityRef(name);
        }

        @Override
        public void writeStartDocument() throws XMLStreamException {
            writer.writeStartDocument();
        }

        @Override
        public void writeStartDocument(String version) throws XMLStreamException {
            writer.writeStartDocument(version);
        }

        @Override
        public void writeStartDocument(String encoding, String version) throws XMLStreamException {
            writer.writeStartDocument(encoding, version);
        }

        @Override
        public void writeCharacters(String text) throws XMLStreamException {
            // Don't indent before text content as it would alter the actual content
            skipAttributes = false;
            needsIndent = false;
            lastWasStartElement = false;
            writer.writeCharacters(text);
        }

        @Override
        public void writeCharacters(char[] text, int start, int len) throws XMLStreamException {
            // Don't indent before text content as it would alter the actual content
            skipAttributes = false;
            needsIndent = false;
            lastWasStartElement = false;
            writer.writeCharacters(text, start, len);
        }

        @Override
        public String getPrefix(String uri) throws XMLStreamException {
            return writer.getPrefix(uri);
        }

        @Override
        public void setPrefix(String prefix, String uri) throws XMLStreamException {
            writer.setPrefix(prefix, uri);
        }

        @Override
        public void setDefaultNamespace(String uri) throws XMLStreamException {
            writer.setDefaultNamespace(uri);
        }

        @Override
        public void setNamespaceContext(NamespaceContext context) throws XMLStreamException {
            writer.setNamespaceContext(context);
        }

        @Override
        public NamespaceContext getNamespaceContext() {
            return writer.getNamespaceContext();
        }

        @Override
        public Object getProperty(String name) throws IllegalArgumentException {
            if (MAPML_INDENT_PROPERTY.equals(name)) {
                return indenting;
            }
            return writer.getProperty(name);
        }

        /**
         * Sets the indenting property for pretty-printing
         *
         * @param indent true to enable pretty-printing with 2-space indents, false for dense markup
         */
        public void setIndenting(boolean indent) {
            this.indenting = indent;
        }

        /**
         * Gets the current indenting state
         *
         * @return true if pretty-printing is enabled
         */
        public boolean isIndenting() {
            return indenting;
        }
    }
}
