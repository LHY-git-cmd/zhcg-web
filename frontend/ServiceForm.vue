<script setup>
import { reactive, ref } from 'vue';
import { modes, resourceTypes } from './platform';

const props = defineProps({ service: Object, people: Array, facilities: Array, pending: Boolean });
const emit = defineEmits(['save', 'cancel']);
const blank = () => ({
  name: '', description: '', category: '项目协作', mode: 'SHARED',
  facilityId: props.facilities[0]?.id || '', protocol: '', instructions: '',
  files: [], collaborators: props.people.map(person => person.id).slice(0, 1),
  editorMayWrite: true, providerMayWrite: true,
  resources: [
    { type: 'DOCUMENT', name: '使用文档', content: '', shared: false },
    { type: 'BOARD', name: '消息板', content: '', shared: false },
    { type: 'TOOL', name: '事项清单', content: '', shared: false },
  ],
});
const form = reactive(props.service ? JSON.parse(JSON.stringify(props.service.template)) : blank());
const uploading = ref(false);
const uploadError = ref('');
function removeFile(purpose) {
  form.files = form.files.filter(item => item.purpose !== purpose);
}
async function selectFile(event, purpose) {
  const file = event.target.files[0];
  if (!file) return;
  event.target.value = '';
  uploadError.value = '';
  if (!file.size || file.size > 1024 * 1024 || !/\.(txt|pdf|docx)$/i.test(file.name)) {
    uploadError.value = '请选择非空的 TXT、PDF 或 DOCX 文件，大小不超过 1 MiB。';
    return;
  }
  uploading.value = true;
  const reader = new FileReader();
  reader.onload = () => {
    removeFile(purpose);
    form.files.push({ purpose, name: file.name, bytes: reader.result.split(',')[1] });
  };
  reader.onerror = () => { uploadError.value = '读取失败，请重新选择文件。'; };
  reader.onloadend = () => { uploading.value = false; };
  reader.readAsDataURL(file);
}
</script>

<template>
  <form class="form-layout" @submit.prevent="!uploading && emit('save', form)">
    <section class="panel form-section">
      <h2>基础信息</h2>
      <div class="form-grid">
        <label>服务名称<input v-model.trim="form.name" placeholder="例如物资盘点协作" maxlength="70" required /></label>
        <label>分类<input v-model.trim="form.category" maxlength="30" required /></label>
      </div>
      <label>服务简介<textarea v-model.trim="form.description" rows="2" maxlength="500" required /></label>
      <div class="form-grid">
        <label>服务协议<textarea v-model.trim="form.protocol" rows="4" maxlength="10000" required /></label>
        <label>使用说明<textarea v-model.trim="form.instructions" rows="4" maxlength="10000" required /></label>
      </div>
      <div class="form-grid">
        <div v-for="(label, purpose) in { PROTOCOL: '协议附件', INSTRUCTIONS: '说明附件' }" :key="purpose">
          <label>{{ label }}<input type="file" accept=".txt,.pdf,.docx" :disabled="uploading" @change="selectFile($event, purpose)" /></label>
          <div v-for="file in form.files.filter(item => item.purpose === purpose)" :key="file.name" class="row">
            {{ file.name }} <button class="text-button danger" type="button" @click="removeFile(purpose)">移除附件</button>
          </div>
        </div>
      </div>
      <small>上传 TXT、PDF 或 DOCX，每份不超过 1 MiB。仅供审核和授权空间内下载。</small>
      <p v-if="uploadError" role="alert">{{ uploadError }}</p>
    </section>
    <section class="panel form-section">
      <h2>空间模式与权限</h2>
      <div class="mode-options">
        <label v-for="(mode, value) in modes" :key="value" class="mode-option" :class="{ selected: form.mode === value }">
          <input v-model="form.mode" type="radio" :value="value" />
          <span><strong>{{ mode.label }}</strong><small>{{ mode.detail }}</small></span>
        </label>
      </div>
      <label v-if="form.mode === 'SHARED'">服务商公共设施
        <select v-model="form.facilityId" required>
          <option disabled value="">请选择设施区</option>
          <option v-for="item in facilities" :key="item.id" :value="item.id">{{ item.name }}</option>
        </select>
      </label>
      <p v-if="form.mode === 'SHARED' && !facilities.length" class="muted">当前没有可用的共享设施，请联系平台管理员恢复。</p>
      <label class="check"><input v-model="form.editorMayWrite" type="checkbox" />允许编辑成员修改本空间资源</label>
      <div v-if="form.mode === 'SEMI_PRIVATE'">
        <strong>服务商协作候选人</strong> · 客户决定是否授权，可随时撤销
        <label v-for="person in people" :key="person.id" class="check">
          <input v-model="form.collaborators" type="checkbox" :value="person.id" />{{ person.name }}
        </label>
      </div>
      <label v-if="form.mode === 'SEMI_PRIVATE'" class="check">
        <input v-model="form.providerMayWrite" type="checkbox" />允许客户授予服务商编辑权限
      </label>
    </section>
    <section class="panel form-section">
      <div class="row between">
        <h2>空间资源模板</h2>
        <button type="button" class="button" :disabled="form.resources.length >= 30"
          @click="form.resources.push({ type: 'DOCUMENT', name: '', content: '', shared: false })">添加资源</button>
      </div>
      <div v-for="(resource, index) in form.resources" :key="index" class="resource-form">
        <div class="form-grid">
          <label>资源类型
            <select v-model="resource.type">
              <option v-for="(name, kind) in resourceTypes" :key="kind" :value="kind">{{ name }}</option>
            </select>
          </label>
          <label>资源名称<input v-model.trim="resource.name" maxlength="70" required /></label>
        </div>
        <label>说明或初始正文<textarea v-model="resource.content" rows="2" maxlength="10000" /></label>
        <div class="row between">
          <label class="check"><input v-model="resource.shared" type="checkbox" />公共模板资源，空间内只读</label>
          <button type="button" class="text-button danger" :disabled="form.resources.length === 1"
            @click="form.resources.splice(index, 1)">移除</button>
        </div>
      </div>
    </section>
    <div class="row end">
      <button type="button" class="button" @click="emit('cancel')">取消</button>
      <button type="submit" class="button primary" :disabled="pending || uploading">{{ pending ? '正在保存…' : '保存草稿' }}</button>
    </div>
  </form>
</template>
