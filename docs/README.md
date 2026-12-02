# 📚 NemeBudget

Welcome to the NemeBudget documentation. This directory contains comprehensive documentation for the project, organized by topic.

## Table of Contents

- [Architecture](./architecture.md) — System architecture, data flow, and component interactions
- [Data Models](./data-model.md) — Database schema, domain models, and serialization
- [LLM Pipeline](./llm-pipeline.md) — On-device AI engine, extraction flow, and verification
- [UI Components](./ui-components.md) — Compose screens, navigation graph, and component reference
- [API Reference](./api-reference.md) — Repository interface, ViewModels, and key services
- [Notifications](./notifications.md) — Notification listener service and transactional gate
- [Development Guide](./development-guide.md) — Build instructions, testing, and coding conventions

## Quick Links

- [Main README](../README.md) — Project overview and features
- [Changelog](../CHANGELOG.md) — Version history
- [Implementation Teaching](../IMPLEMENTATION_TEACHING.md) — Design decisions and lessons learned
- [Dev Plans](../DEV1_FRONTEND_PLAN.md) & [Dev2](../DEV2_BACKEND_AI_PLAN.md) — Development roadmaps

## Project Summary

**NemeBudget** is a local-first Android budgeting app that uses an on-device LLM to automatically parse bank transaction notifications into categorized transactions. All processing happens on the device — no cloud backend, no API fees.

- **Min SDK:** 24 (Android 7.0)
- **Target SDK:** 36
- **Language:** Kotlin + Jetpack Compose
- **Architecture:** MVVM with Repository pattern
- **Database:** Room + SQLCipher (AES-256 encrypted)
- **AI Engine:** Google LiteRT (litertlm-android)

## File Structure

```
docs/
├── README.md              ← You are here (index)
├── architecture.md        ← System architecture, data flow, component diagram
├── data-model.md          ← Database schema, domain models, JSON serialization
├── llm-pipeline.md        ← LLM engine, extraction, verification, rules
├── ui-components.md       ← Compose screens, navigation, UI patterns
├── api-reference.md       ← Repository, ViewModels, key services
├── notifications.md       ← Notification listener, transactional gate
└── development-guide.md   ← Build, test, conventions
```
