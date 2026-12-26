# AGENTS.md — MetalRTS Development Rules

# Project Identity

MetalRTS is an add-on for MetalRender. It is designed exclusively to integrate with MetalRender's lighting and rendering engine.

# Rendering Engine Restrictions

- Do not port MetalRTS to other rendering engines.
- Do not add compatibility layers for competing Metal-based rendering modifications.
- Do not replace MetalRender's API or rendering hooks with another engine's implementation.
- Preserve MetalRender as the exclusive rendering backend.

# Human Authorization

- AI agents must not independently initiate or implement ports to other rendering engines.
- Any proposed change involving rendering-engine compatibility must be referred to the human maintainer for approval.
- AI agents must not interpret requests to improve performance or compatibility as permission to introduce another rendering backend.

# AI-Assisted Development

AI coding assistants may freely help with:
- Bug fixes.
- Performance improvements.
- Shader development.
- Rendering optimizations.
- Documentation.
- MetalRender integration improvements.

All changes must preserve MetalRTS's intended MetalRender-only architecture.
