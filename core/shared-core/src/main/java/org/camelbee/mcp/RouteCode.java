/*
 * Copyright 2023 Rahmi Ege Karaosmanoglu
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.camelbee.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.camel.CamelContext;
import org.apache.camel.model.EndpointRequiredDefinition;
import org.apache.camel.model.ExpressionNode;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.ProcessorDefinitionHelper;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SetHeaderDefinition;
import org.apache.camel.model.SetHeadersDefinition;
import org.apache.camel.model.SetPropertyDefinition;
import org.apache.camel.model.SetVariableDefinition;
import org.apache.camel.model.SetVariablesDefinition;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.SensitiveUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.config.PropertyResolver;
import org.camelbee.debugger.model.route.CamelRoute;
import org.camelbee.debugger.service.RouteContextService;
import org.camelbee.masking.Masker;
import org.camelbee.utils.ExchangeUtils;
import org.camelbee.utils.UriSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shows the code of a route and the settings it uses.
 *
 * <p>The code is what Camel prints of the loaded route, so a route written in Java is shown as YAML
 * or XML. Settings are only the ones the route refers to and the ones of its components, never all
 * of them. Private values are masked in both.
 */
public class RouteCode {

  private static final Logger LOGGER = LoggerFactory.getLogger(RouteCode.class);

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\??([^{}]+)}}");

  private static final Pattern SCHEME = Pattern.compile("(?:^|[\\[{,])([a-z][a-z0-9+.\\-]*):");

  private static final String COMPONENT_PREFIX = "camel.component.";

  /** Used even when the application switched masking off: settings hold real credentials. */
  private static final Masker DEFAULT_MASKER = Masker.withDefaults();

  private final CamelContext camelContext;
  private final RouteContextService routes;
  private final PropertyResolver properties;
  private final Supplier<Iterable<String>> propertyNames;

  /**
   * Constructor.
   *
   * @param camelContext  the application.
   * @param routes        its routes.
   * @param properties    reads a setting.
   * @param propertyNames the names of all settings.
   */
  public RouteCode(CamelContext camelContext, RouteContextService routes, PropertyResolver properties,
      Supplier<Iterable<String>> propertyNames) {
    this.camelContext = camelContext;
    this.routes = routes;
    this.properties = properties;
    this.propertyNames = propertyNames;
  }

  /**
   * The code and settings of a route.
   *
   * @param routeId the route.
   * @return them, as JSON.
   * @throws IllegalArgumentException when there is no such route.
   */
  JsonObject describe(String routeId) {
    final RouteDefinition definition = routeId == null ? null
        : ((ModelCamelContext) camelContext).getRouteDefinition(routeId);
    if (definition == null) {
      throw new IllegalArgumentException("There is no route with the id " + routeId);
    }
    final CamelRoute route = routes.getCamelRoutes().stream()
        .filter(candidate -> routeId.equals(candidate.getId())).findFirst().orElse(null);

    final JsonObject result = new JsonObject();
    result.put("routeId", routeId);
    final String printed = print(definition, result);
    result.put("code", mask(printed, definition));
    result.put("settings", settings(printed + addresses(definition), route));
    return result;
  }

  /** The printers are optional modules of Camel, so this falls back to the simple description. */
  private String print(RouteDefinition definition, JsonObject result) {
    try {
      final String yaml = PluginHelper.getModelToYAMLDumper(camelContext).dumpModelAsYaml(camelContext, definition);
      result.put("format", "yaml");
      return yaml;
    } catch (Exception e) {
      LOGGER.debug("CamelBee: no YAML of route {}", definition.getId(), e);
    }
    try {
      final String xml = PluginHelper.getModelToXMLDumper(camelContext).dumpModelAsXml(camelContext, definition);
      result.put("format", "xml");
      return xml;
    } catch (Exception e) {
      LOGGER.debug("CamelBee: no XML of route {}", definition.getId(), e);
    }
    result.put("format", "text");
    result.put("note", "Add camel-yaml-io (on Quarkus: camel-quarkus-yaml-io) to the application to see the complete route.");
    final StringBuilder text = new StringBuilder().append(definition.getInput());
    definition.getOutputs().forEach(output -> text.append("\n  -> ").append(output));
    return text.toString();
  }

  private static String mask(String code, RouteDefinition definition) {
    String masked = code;
    for (String value : privateValues(definition)) {
      masked = masked.replace(value, Masker.MASK);
    }
    final Masker masker = ExchangeUtils.getMasker();
    return masker.maskBody(DEFAULT_MASKER.maskBody(UriSanitizer.sanitize(maskDefaults(masked), masker)));
  }

  /** {@code {{db.password:secret}}}: the default value of a private setting is private too. */
  private static String maskDefaults(String code) {
    return PLACEHOLDER.matcher(code).replaceAll(placeholder -> {
      final String text = placeholder.group(1);
      final int colon = text.indexOf(':');
      return Matcher.quoteReplacement(colon > 0 && isPrivate(text.substring(0, colon))
          ? "{{" + text.substring(0, colon + 1) + Masker.MASK + "}}" : placeholder.group());
    });
  }

  /** {@code setHeader("Authorization", constant("..."))}: the name is private, the value has no key. */
  private static List<String> privateValues(RouteDefinition definition) {
    final List<ProcessorDefinition<?>> outputs = definition.getOutputs();
    final List<String> values = new ArrayList<>();
    ProcessorDefinitionHelper.filterTypeInOutputs(outputs, SetHeaderDefinition.class)
        .forEach(header -> addIfPrivate(values, header.getName(), header));
    ProcessorDefinitionHelper.filterTypeInOutputs(outputs, SetPropertyDefinition.class)
        .forEach(property -> addIfPrivate(values, property.getName(), property));
    ProcessorDefinitionHelper.filterTypeInOutputs(outputs, SetHeadersDefinition.class)
        .forEach(headers -> headers.getHeaders()
            .forEach(header -> addIfPrivate(values, header.getName(), header)));
    ProcessorDefinitionHelper.filterTypeInOutputs(outputs, SetVariableDefinition.class)
        .forEach(variable -> addIfPrivate(values, variable.getName(), variable));
    ProcessorDefinitionHelper.filterTypeInOutputs(outputs, SetVariablesDefinition.class)
        .forEach(variables -> variables.getVariables()
            .forEach(variable -> addIfPrivate(values, variable.getName(), variable)));
    return values;
  }

  private static void addIfPrivate(List<String> values, String name, ExpressionNode node) {
    if (name != null && isPrivate(name) && node.getExpression() != null) {
      final String value = node.getExpression().getExpression();
      if (value != null && !value.isBlank()) {
        values.add(value);
        // as the printers of YAML and XML write it
        values.add(value.replace("\\", "\\\\").replace("\"", "\\\""));
        values.add(value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"));
        values.add(value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
      }
    }
  }

  /** The addresses as they were written. In the simple description Camel hides a part of them. */
  private static String addresses(RouteDefinition definition) {
    final StringBuilder addresses = new StringBuilder("\n").append(definition.getInput().getEndpointUri());
    for (Object output : ProcessorDefinitionHelper.filterTypeInOutputs(definition.getOutputs(), ProcessorDefinition.class)) {
      if (output instanceof EndpointRequiredDefinition endpoint) {
        addresses.append('\n').append(endpoint.getEndpointUri());
      }
    }
    return addresses.toString();
  }

  private JsonArray settings(String code, CamelRoute route) {
    final Map<String, String> found = new TreeMap<>();

    final Matcher placeholder = PLACEHOLDER.matcher(code);
    while (placeholder.find()) {
      final String text = placeholder.group(1);
      final int colon = text.indexOf(':');
      final String key = colon < 0 ? text : text.substring(0, colon);
      found.put(key, properties.resolve(key).orElse(colon < 0 ? null : text.substring(colon + 1)));
    }

    final Set<String> prefixes = componentPrefixes(route);
    for (String key : propertyNames.get()) {
      if (prefixes.stream().anyMatch(key::startsWith)) {
        found.put(key, properties.resolve(key).orElse(null));
      }
    }

    final JsonArray settings = new JsonArray();
    found.forEach((key, value) -> {
      final JsonObject setting = new JsonObject();
      setting.put("key", key);
      setting.put("value", maskSetting(key, value));
      settings.add(setting);
    });
    return settings;
  }

  private static Set<String> componentPrefixes(CamelRoute route) {
    final Set<String> prefixes = new TreeSet<>();
    if (route != null) {
      final StringBuilder addresses = new StringBuilder(route.getInput());
      route.getOutputs().forEach(output -> addresses.append(',').append(output.getDescription()));
      final Matcher scheme = SCHEME.matcher(addresses);
      while (scheme.find()) {
        prefixes.add(COMPONENT_PREFIX + scheme.group(1) + ".");
      }
    }
    return prefixes;
  }

  private static String maskSetting(String key, String value) {
    if (value == null) {
      return null;
    }
    if (isPrivate(key)) {
      return Masker.MASK;
    }
    final Masker masker = ExchangeUtils.getMasker();
    return masker.maskBody(DEFAULT_MASKER.maskBody(UriSanitizer.sanitize(value, masker)));
  }

  private static boolean isPrivate(String key) {
    return ExchangeUtils.getMasker().isSensitiveKey(key) || DEFAULT_MASKER.isSensitiveKey(key)
        || SensitiveUtils.containsSensitive(key.substring(key.lastIndexOf('.') + 1));
  }
}
