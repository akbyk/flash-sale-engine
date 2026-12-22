# ADR-010: k3s on one Oracle Always Free Ampere VM, Helm, no GitOps operator

## Status

Accepted, 2026-12-22

## Context

We want real Kubernetes, free.

## Decision

k3s single node, our own Helm chart, deploys pushed from GitHub Actions.

## Consequences

Real Kubernetes objects (Deployments, StatefulSets, probes, NetworkPolicies, Ingress) at zero cost; no high availability.

## Alternatives considered

Managed Kubernetes (OKE control plane, or other clouds) costs money or has tighter free limits. Argo CD (good practice, but about 500 MB of memory). Docker Compose only (simpler, but does not show Kubernetes skills; used in Phase 1 as a stepping stone).
