package com.innospots.nexus.ai.mcp.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.innospots.nexus.ai.mcp.support.McpFixtureEndpoint;
import com.innospots.nexus.console.mcp.McpTool;
import org.junit.jupiter.api.Test;

class McpAnnotationSchemaBuilderTest {

    private final McpAnnotationSchemaBuilder builder = new McpAnnotationSchemaBuilder(new ObjectMapper());

    @Test
    void buildsInputSchemaFromPathQueryAndBodyAnnotations() throws Exception {
        Method method = McpFixtureEndpoint.class.getMethod("greeting", String.class);
        McpTool tool = method.getAnnotation(McpTool.class);

        ObjectNode schema = builder.inputSchema(method, tool);

        assertThat(schema.path("type").asText()).isEqualTo("object");
        assertThat(schema.path("additionalProperties").asBoolean()).isFalse();
        assertThat(schema.path("properties").has("name")).isTrue();
        assertThat(schema.path("properties").path("name").path("description").asText())
                .isEqualTo("Display name");
        assertThat(schema.path("required").toString()).contains("name");
    }

    @Test
    void unwrapsResultWrapperForOutputSchema() throws Exception {
        Method method = McpFixtureEndpoint.class.getMethod("greeting", String.class);
        McpTool tool = method.getAnnotation(McpTool.class);

        ObjectNode schema = builder.outputSchema(method, tool);

        assertThat(schema.path("type").asText()).isEqualTo("object");
        assertThat(schema.path("properties").has("message")).isTrue();
        assertThat(schema.path("properties").path("message").path("description").asText())
                .isEqualTo("Greeting text");
        assertThat(schema.has("properties")).isTrue();
        assertThat(schema.path("properties").has("success")).isFalse();
    }
}
