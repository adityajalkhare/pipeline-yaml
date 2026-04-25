# Pipeline As YAML - Next Generation

A Jenkins plugin that lets you define pipelines in YAML. Transpiles `Jenkinsfile.yaml` to Declarative Pipeline Groovy at runtime.

---

## Extending the Step Registry

The plugin ships with ~80 built-in typed steps and auto-discovers every other installed plugin step via `StepDescriptor.all()`. For steps where you want richer YAML schema (custom validation, named parameter types, IDE autocompletion), implement `YamlStepDescriptor`:

```java
import io.jenkins.plugins.pipeline_as_yaml_ng.registry.YamlStepDescriptor;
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

Note: the static JSON Schema served at `${JENKINS_URL}/pipeline-as-yaml-ng/schema` covers built-in typed steps only. Auto-discovered steps are valid at runtime but not listed in the offline schema file.

