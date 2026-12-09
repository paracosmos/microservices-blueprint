{{- define "matoo.labels" -}}
app.kubernetes.io/part-of: {{ .root.Chart.Name }}
app.kubernetes.io/managed-by: {{ .root.Release.Service }}
app.kubernetes.io/instance: {{ .root.Release.Name }}
helm.sh/chart: {{ printf "%s-%s" .root.Chart.Name .root.Chart.Version }}
{{ include "matoo.selector" . }}
{{- end }}

{{- define "matoo.selector" -}}
app.kubernetes.io/name: {{ .name }}
{{- end }}

{{- define "matoo.image" -}}
{{- $img := .root.Values.image -}}
{{- if $img.registry -}}
{{ printf "%s/%s:%s" $img.registry .svc.image (.svc.tag | default $img.tag) }}
{{- else -}}
{{ printf "%s:%s" .svc.image (.svc.tag | default $img.tag) }}
{{- end -}}
{{- end }}

{{/* Autoscaling settings of a service: the chart default with the service's overrides. */}}
{{- define "matoo.autoscaling" -}}
{{- toYaml (mustMergeOverwrite (deepCopy .root.Values.autoscaling) (default dict .svc.autoscaling)) -}}
{{- end }}

{{/* Lowest replica count a service runs with. */}}
{{- define "matoo.minReplicas" -}}
{{- $as := include "matoo.autoscaling" . | fromYaml -}}
{{- if $as.enabled }}{{ $as.minReplicas }}{{ else }}{{ .svc.replicas }}{{ end -}}
{{- end }}
