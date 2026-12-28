# 0004 · Workspace navigation

Accepted for the local CRM frontend.

Users need room for dense records and an unambiguous workspace identity. Use one group of role-aware section buttons across viewport widths. The desktop sidebar has expanded and compact layouts. At phone widths the section group stacks above the page. The header keeps the workspace name visible, and the workspace chooser keeps names available when initials would be ambiguous.

Only the desktop width preference is stored in the browser. A blocked storage write must leave the current toggle working. Changing width leaves records, queries, focusable forms and drafts mounted. Changing workspace resets the section to settings and remounts scoped content. Session, membership and record authorization stay on the existing server paths.

## Automatic expansion

Default to the compact rail when a workspace is active and the user has no saved width preference. Mouse entry above the mobile breakpoint temporarily opens a wider panel over the page. Keep the original grid track so forms and records do not move. Mouse exit or Escape ends the preview. Keep a keyboard-focused workspace visible until focus moves. Pinning the sidebar is an explicit persistent choice. Touch and keyboard users can still expand the sidebar manually. Reduced motion disables width transitions.

## Sidebar finish

The navigation uses a light translucent surface with a reflective edge. The collapsed rail retains its width when content overflows. On short screens users can scroll the rail and use the keyboard to reach every action.

## Record presentation and motion

The content area owns its transitions and keeps navigation mounted across sections. Opening a different workspace remounts its content. Member filtering and record search and sorting apply only to the current authorized result page. Pagination uses the original server order and cursor. Reduced motion suppresses the entry, row, dialog and form transitions.

## Local list motion

Animate the movement of retained rows when a search, member status filter or sort changes. Use element identity to keep state and focus, cap travel at 110 pixels and skip positional measurements under reduced motion. Keep animations within the content area and dialogs so sidebar behavior stays independent.

## Blue workspace surfaces

A static blue gradient sits behind three translucent SVG waves. Apply blur to panel containers and standalone controls so long record lists share one backdrop. Dialogs use a blurred backdrop to keep content legible. The sign-in surface, record lists, forms, settings panels and dialogs share a common tint and blur. Floating panels use matching edge highlights and shadows. Sidebar hover behavior remains independent. Reduced transparency replaces the wave and translucent panels with solid backgrounds.

Each contour combines two travelling swells. Their layers cycle over 30, 23 and 18 seconds. Only the SVG paths change during animation. Reduced motion and reduced transparency both disable its motion.

The workspace header uses the same 27px corner radius as the sidebar. A 5px outer inset aligns their top edges on desktop and separates the stacked bars on mobile.

The sticky workspace header stays 5px below the viewport edge. Its stacking order keeps it above scrolling controls and below the expanded sidebar. Root scroll padding reserves space for keyboard focus.

The sidebar and sticky header share a lighter glass surface with 8px blur, rounded highlights and pill controls. A local pointer highlight follows mouse movement without rerendering the app. Reduced motion disables this effect and reduced transparency keeps an opaque background.

## Sign-in and workspace data

The local web server proxies API and OpenID Connect paths to the Spring service. An unauthenticated session opens the sign-in panel. Keycloak owns the credential form and the local theme inherits its templates. The CRM receives a server session after the callback. CRM sign-out invalidates the app session while identity provider sessions follow their own policy.

Custom field definitions load inside the selected workspace and record type. The Pipelines view follows the same role-aware navigation as Leads, Accounts and Contacts. Server-side authorization remains authoritative.
