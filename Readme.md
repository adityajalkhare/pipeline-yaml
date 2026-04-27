# YAML Pipeline

A Jenkins plugin that lets you define Declarative pipelines in YAML. Transpiles `Jenkinsfile.yaml` to Pipeline Groovy at runtime, with cross-repo template inheritance and 1800+ auto-discovered plugin steps.

---

## Extending the Step Registry

The plugin auto-discovers every installed plugin step via `StepDescriptor.all()` and `DescribableModel`. For steps where you want richer YAML schema (custom validation, named parameter types, IDE autocompletion), implement `YamlStepDescriptor`:

```java
import io.jenkins.plugins.pipeline.yaml.registry.YamlStepDescriptor;
import hudson.Extension;
import java.util.LinkedHashMap;
import java.util.Map;

@Extension
public class MyStepYamlDescriptor extends YamlStepDescriptor {

    @Override
    public String getFunctionName() { return "myStep"; }

    @Override
    public Map<String, Class<?>> getParamTypes() {
        Map<String, Class<?>> m = new LinkedHashMap<>();
        m.put("url",      String.class);
        m.put("timeout",  Integer.class);
        m.put("failFast", Boolean.class);
        return m;
    }
}
```

The `@Extension` annotation registers it with Jenkins. The `StepRegistry` picks it up on load and gives it priority over the generic reflection-based entry for the same function name.

Available overrides:

- `getFunctionName()` (required) - the Groovy step function name
- `getDisplayName()` - human-readable label, defaults to `getFunctionName()`
- `getParamTypes()` - ordered map of param name to Java type, used for type coercion and schema generation
- `getPrimaryParamName()` - if set, a bare string value maps to this param (e.g. `sh: 'echo hi'` maps to `script`)
- `takesBlock()` - return `true` if the step accepts nested `steps:` (wrapper steps)
- `getArgKinds()` - per-parameter `ArgKind` hints (`MAP`, `LIST`, etc.) that drive the generic converter paths without writing a typed visitor

The JSON Schema served at `${JENKINS_URL}/pipeline-yaml/schema` reflects all steps discovered on that controller. When accessed offline (no Jenkins), it falls back to a permissive static schema.

