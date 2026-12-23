<script setup>
import { ref } from 'vue';
const props = defineProps({ files: Array, path: String });
const error = ref('');
async function download(file) {
  error.value = '';
  const response = await fetch(`/api/${props.path}/files/${file.purpose}`, { headers: { 'X-Local-Platform': '1' } });
  if (!response.ok) {
    error.value = (await response.json()).message;
    return;
  }
  const link = document.createElement('a');
  link.href = URL.createObjectURL(await response.blob());
  link.download = file.name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}
</script>
<template>
  <div v-if="files?.length"><h2>附件</h2>
    <button v-for="file in files" :key="file.id" class="text-button" @click="download(file)">
      ↓ {{ file.purpose === 'PROTOCOL' ? '协议' : '说明' }} · {{ file.name }}
    </button>
    <p role="alert">{{ error }}</p>
  </div>
</template>
