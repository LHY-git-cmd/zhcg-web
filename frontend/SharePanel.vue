<script setup>
import { computed, ref } from 'vue';
import QRCode from 'ant-design-vue/es/qrcode';
import AButton from 'ant-design-vue/es/button';

const props = defineProps({ type: String, id: String, title: String });
const url = computed(() => `${location.origin}/#/${props.type}/${encodeURIComponent(props.id)}`);
const feedback = ref('');
async function share(wechat) {
  try {
    if (wechat && navigator.share) {
      await navigator.share({ title: props.title, url: url.value });
      feedback.value = '已交给系统分享，请在微信中确认是否发送成功。';
    } else {
      await navigator.clipboard.writeText(url.value);
      feedback.value = wechat ? '链接已复制，请粘贴至微信。本机链接无法在其他设备打开。' : '已复制链接。';
    }
  } catch (error) {
    feedback.value = error.name === 'AbortError' ? '已取消分享。' : '请手动复制上方链接。';
  }
}
</script>
<template>
  <section class="share-panel">
    <h2>{{ type === 'spaces' ? '分享空间入口' : '分享服务' }}</h2>
    <div class="row">
      <QRCode :value="url" :size="172" :include-margin="true" />
      <div class="share-actions">
        <p>{{ type === 'spaces' ? '仅已授权成员可进入。' : '链接指向商城详情，不授予空间权限。' }}本机地址仅限当前电脑使用。</p>
        <a :href="url" target="_blank" rel="noopener">{{ url }}</a>
        <div class="row"><AButton @click="share(false)">复制链接</AButton><AButton @click="share(true)">分享到微信</AButton></div>
        <p role="status">{{ feedback }}</p>
      </div>
    </div>
  </section>
</template>
