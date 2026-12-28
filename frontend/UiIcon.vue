<script setup>
defineProps({ name: { type: String, required: true } });
</script>

<template>
  <svg class="ui-icon" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <g v-if="name === 'apps'" fill="currentColor" stroke="none">
      <rect x="2" y="3" width="8.5" height="8.5" rx="2" />
      <rect x="13" y="2" width="8" height="8" rx="2" transform="rotate(30 17 6)" opacity=".72" />
      <rect x="2" y="13.5" width="8.5" height="8.5" rx="2" />
      <rect x="12.5" y="13.5" width="8.5" height="8.5" rx="2" />
    </g>
    <path v-else-if="name === 'shop'" d="M4 11v9h16v-9M2 8l2-5h16l2 5a2.5 2.5 0 0 1-5 0 2.5 2.5 0 0 1-5 0 2.5 2.5 0 0 1-5 0 2.5 2.5 0 0 1-5 0ZM9 20v-6h6v6" />
    <path v-else-if="name === 'layers'" d="m12 2 10 5-10 5L2 7zM2 12l10 5 10-5M2 17l10 5 10-5" />
    <g v-else-if="name === 'server'">
      <rect x="3" y="3" width="18" height="7" rx="2" /><rect x="3" y="14" width="18" height="7" rx="2" />
      <path d="M7 6.5h.5M7 17.5h.5M14 6.5h3M14 17.5h3" />
    </g>
    <path v-else-if="name === 'manage'" d="M12 2 3 7v10l9 5 9-5V7zM3 7l9 5 9-5M12 12v10M7.5 4.5l9 5" />
    <path v-else-if="name === 'review'" d="M12 2c3 2 6 3 9 3 0 9-2 13-9 17C5 18 3 14 3 5c3 0 6-1 9-3ZM8 12l3 3 5-6" />
    <path v-else-if="name === 'repair'" d="M21 7a6 6 0 0 1-7.8 7.2l-6.6 6.6a2.55 2.55 0 0 1-3.6-3.6l6.6-6.6A6 6 0 0 1 17 3l-4 4 3.7 3.7zM5 19h.1" />
    <g v-else-if="name === 'tasks'">
      <rect x="8" y="2" width="8" height="4" rx="1.5" />
      <path d="M8 4H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2h-2M8 13l3 3 5-6" />
    </g>
    <path v-else-if="name === 'folder'" d="M3 18V6a2 2 0 0 1 2-2h5l2 3h6a2 2 0 0 1 2 2v2M3 18l2-7h17l-2 7q-.5 2-2.5 2H5q-2 0-2-2z" />
    <g v-else-if="name === 'search'">
      <circle cx="10.5" cy="10.5" r="7.5" /><path d="m16 16 5 5" />
    </g>
    <path v-else-if="name === 'down'" d="m6 9 6 6 6-6" />
    <path v-else-if="name === 'arrow'" d="M3 12h17m-7-7 7 7-7 7" />
    <path v-else-if="name === 'check'" d="m4 12 5 5L20 6" />
    <path v-else-if="name === 'close'" d="m5 5 14 14M5 19 19 5" />
    <g v-else-if="name === 'person'" stroke="none">
      <path fill="#ed7522" d="M2 24a10 9 0 0 1 20 0" />
      <path fill="#fff" d="M9 15h6l-3 6z" />
      <rect x="6" y="4" width="12" height="12" rx="6" fill="#ffbd82" />
      <path fill="#633c27" d="M6 11C3 2 11 0 15 3q6 0 3 8l-3-5q-3 3-8 2z" />
      <path d="M10 10v.2m4-.2v.2" stroke="#633c27" stroke-width="1.3" />
    </g>
  </svg>
</template>
