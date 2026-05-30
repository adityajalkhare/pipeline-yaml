# YAML Shared Libraries - Examples

This directory contains working examples of YAML shared libraries and pipelines that consume them.

## Directory Layout

```
my-yaml-library/
  library.yaml              # manifest (required)
  steps/
    build-maven.yaml        # step export
    deploy-k8s.yaml
  stages/
    integration-test.yaml   # stage export
  scripts/
    parse-version.yaml      # script export (returns a value)
  pipelines/
    java-service.yaml       # full pipeline template
```

## Quick Start

1. Create a `library.yaml` manifest in your library repo root (see [manifest.yaml](manifest.yaml))
2. Define exports under `steps/`, `stages/`, `scripts/`, or `pipelines/`
3. Reference the library from your pipeline (see [consumer-pipeline.yaml](consumer-pipeline.yaml))

## Files in This Directory

| File | Description |
|------|-------------|
| [manifest.yaml](manifest.yaml) | Example library manifest with all export types |
| [steps/build-maven.yaml](steps/build-maven.yaml) | Step export with typed inputs |
| [steps/deploy-k8s.yaml](steps/deploy-k8s.yaml) | Step export with enum input |
| [stages/integration-test.yaml](stages/integration-test.yaml) | Stage export with conditional agent |
| [scripts/parse-version.yaml](scripts/parse-version.yaml) | Script export that returns a value |
| [pipelines/java-service.yaml](pipelines/java-service.yaml) | Full pipeline template |
| [consumer-pipeline.yaml](consumer-pipeline.yaml) | Pipeline that uses the library |

## How Libraries are Referenced

Pipelines declare library dependencies in two parts:

```yaml
resources:
  repositories:
    - repository: platform       # alias used below
      type: git
      url: https://github.com/myorg/platform-lib.git
      ref: v2.0.0
      credentials: github-pat   # optional Jenkins credential ID

yamlLibraries:
  - name: platform               # local name for use: calls
    repository: platform         # matches resources.repositories[].repository
    version: "2.0.0"            # must match manifest version exactly
```

Then call exports with `use:`:

```yaml
steps:
  - use: platform/buildMaven
    inputs:
      goals: clean package
      jdk: "21"
```

## Trust Model

By default, `script:` exports run inside the Jenkins CPS sandbox. Admins can mark
specific library repos as trusted so their scripts bypass the sandbox.

Step and stage exports are pure YAML - they inline as typed YAML and never execute
arbitrary Groovy, so trust settings don't affect them.

## Schema Reference

See [docs/yaml-shared-library-schema.md](../../yaml-shared-library-schema.md) for the full schema contract.
