package com.devarena.scenario.loader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.validation.Validator;
import org.springframework.core.io.Resource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

/** 先解析普通的 YAML 数据，再严格绑定到指定的 record，不改变 HTTP 接口的 JSON 配置。 */
final class ScenarioYamlReader {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(String.class, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    private final Validator validator;

    ScenarioYamlReader(Validator validator) {
        this.validator = validator;
    }

    <T> T read(Resource source, Class<T> type) {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(16);

        try (InputStream input = source.getInputStream()) {
            Object document = new Yaml(new SafeConstructor(options)).load(input);
            if (!(document instanceof Map<?, ?>)) {
                throw invalid(source, "文件不能为空，根节点必须是映射");
            }
            checkTypes(source, "", document);
            T value = MAPPER.convertValue(document, type);
            var errors = validator.validate(value);
            if (!errors.isEmpty()) {
                String details = errors.stream()
                        .map(error -> error.getPropertyPath() + " " + error.getMessage())
                        .sorted().collect(Collectors.joining("，"));
                throw invalid(source, details);
            }
            return value;
        } catch (MarkedYAMLException ex) {
            String line = ex.getProblemMark() == null ? "" : "第 " + (ex.getProblemMark().getLine() + 1) + " 行 ";
            throw invalid(source, line + ex.getProblem());
        } catch (JacksonException ex) {
            throw invalid(source, bindingError(ex));
        } catch (YAMLException | IllegalArgumentException ex) {
            throw invalid(source, ex.getMessage());
        } catch (IOException ex) {
            throw new IllegalStateException("无法读取场景文件 " + source.getDescription(), ex);
        }
    }

    // 在 Jackson 转换之前检查 YAML 原始类型，防止日期和非文本键被悄悄转换。
    private void checkTypes(Resource source, String path, Object node) {
        if (node instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String name) || name.isBlank()) {
                    throw invalid(source, path + " 的键必须为非空字符串，必要时请加引号");
                }
                checkTypes(source, path.isEmpty() ? name : path + "." + name, entry.getValue());
            }
        } else if (node instanceof List<?> items) {
            for (int i = 0; i < items.size(); i++) {
                checkTypes(source, path + "[" + i + "]", items.get(i));
            }
        } else if (node == null) {
            throw invalid(source, path + " 不能为 null，可选字段可以省略");
        } else if (!(node instanceof String || node instanceof Integer || node instanceof Long || node instanceof Boolean)) {
            throw invalid(source, path + " 只支持字符串、整数或布尔值，日期和时间请加引号");
        }
    }

    // 保留 rules[1].kind 这样的配置路径，避免把内部类名和原始配置值写入启动日志。
    private String bindingError(JacksonException ex) {
        var field = new StringBuilder();
        for (var ref : ex.getPath()) {
            if (ref.getPropertyName() == null) {
                field.append('[').append(ref.getIndex()).append(']');
            } else {
                if (!field.isEmpty()) {
                    field.append('.');
                }
                field.append(ref.getPropertyName());
            }
        }
        if (ex instanceof UnrecognizedPropertyException) {
            return "未知字段 " + field;
        }
        if (ex instanceof MismatchedInputException mismatch && mismatch.getTargetType() != null) {
            Class<?> type = mismatch.getTargetType();
            return field + " 应为 " + (type.isEnum() ? Arrays.toString(type.getEnumConstants()) : type.getSimpleName());
        }
        return field + " 无法绑定，请检查字段类型或空值";
    }

    static IllegalStateException invalid(Resource source, String reason) {
        return new IllegalStateException("场景配置错误 " + source.getDescription() + "，" + reason);
    }
}
