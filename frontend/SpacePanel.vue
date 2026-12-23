<script setup>
import { computed, ref, watch } from 'vue';
import Attachments from './Attachments.vue';
import SharePanel from './SharePanel.vue';
import { api, eventTypes, dateText, memberRoles, modes, resourceTypes } from './platform';

const props = defineProps({ view: Object });
const emit = defineEmits(['refresh', 'notice']);
const tab = ref('resources');
const selected = ref('');
const content = ref('');
const newEntry = ref('');
const invited = ref('');
const inviteAs = ref('READER');
const busy = ref(false);
const selectedResource = computed(() => props.view.resources.find(resource => resource.id === selected.value));
const editable = computed(() => props.view.canWrite && !selectedResource.value?.shared);

watch(() => props.view.space.id, () => {
  tab.value = 'resources';
  selected.value = props.view.resources[0]?.id ?? '';
  invited.value = '';
}, { immediate: true });

watch(selectedResource, resource => {
  content.value = resource?.content ?? '';
  newEntry.value = '';
}, { immediate: true });

async function run(callback, message) {
  if (busy.value) return;
  busy.value = true;
  try {
    await callback();
    emit('refresh');
    if (message) emit('notice', message);
  } catch (error) {
    emit('notice', error.message, 'error');
  } finally {
    busy.value = false;
  }
}

function change(operation, value, entryId) {
  return run(() => api(`/spaces/${props.view.space.id}/resources/${selected.value}`, 'PATCH', { operation, value, entryId }),
    { EDIT: '文档已保存', ADD: selectedResource.value?.type === 'BOARD' ? '消息已发布' : '事项已添加' }[operation]);
}

function changeMember(accountId, role) {
  return run(async () => {
    const path = `/spaces/${props.view.space.id}/members/${accountId}`;
    if (role) await api(path, 'PUT', { editor: role === 'EDITOR' });
    else await api(path, 'DELETE');
    invited.value = '';
  }, role ? '成员权限已保存' : '成员已移除');
}
</script>

<template>
  <section class="space-banner">
    <div>
      <span class="pill" :class="view.space.mode.toLowerCase()">{{ modes[view.space.mode].label }}</span>
      <h1>{{ view.space.name }}</h1>
      <p>{{ view.space.template.name }} · {{ view.canWrite ? '可协作' : '只读访问' }}</p>
    </div>
    <div class="space-facility"><span>设施区</span><strong>{{ view.space.facility.name }}</strong></div>
  </section>
  <div class="segmented room-nav" aria-label="空间功能">
    <button :class="{ active: tab === 'resources' }" @click="tab = 'resources'">帮区资源</button>
    <button :class="{ active: tab === 'members' }" @click="tab = 'members'">成员与角色</button>
    <button :class="{ active: tab === 'facility' }" @click="tab = 'facility'">设施与说明</button>
    <button :class="{ active: tab === 'share' }" @click="tab = 'share'">分享与记录</button>
  </div>
  <div v-if="tab === 'resources'" class="workspace-grid">
    <aside class="panel resource-list" aria-label="空间资源">
      <button v-for="resource in view.resources" :key="resource.id" :class="{ selected: selected === resource.id }"
        @click="selected = resource.id">
        <span>{{ resource.name }}</span><small>{{ resourceTypes[resource.type] }}{{ resource.shared ? ' · 公共只读' : '' }}</small>
      </button>
    </aside>
    <section v-if="selectedResource" class="panel panel-pad resource-pane">
      <div class="row between">
        <h2>{{ selectedResource.name }}</h2>
        <span class="pill neutral">{{ editable ? '可编辑' : '只读' }}</span>
      </div>
      <template v-if="selectedResource.type === 'DOCUMENT'">
        <form v-if="editable" @submit.prevent="change('EDIT', content)">
          <label>文档正文<textarea v-model="content" rows="10" maxlength="10000" /></label>
          <button type="submit" class="button primary" :disabled="busy">保存文档</button>
        </form>
        <p v-else class="preserve">{{ selectedResource.content || '暂无正文。' }}</p>
      </template>
      <template v-else>
        <p v-if="selectedResource.content" class="muted preserve">{{ selectedResource.content }}</p>
        <div v-if="!selectedResource.entries.length" class="empty compact">
          {{ selectedResource.type === 'BOARD' ? '消息板暂无消息。' : '暂未添加事项。' }}
        </div>
        <article v-for="entry in selectedResource.entries" :key="entry.id" class="entry">
          <input v-if="selectedResource.type === 'TOOL'" type="checkbox" :checked="entry.done" :disabled="!editable || busy"
            :aria-label="entry.text" @click.prevent="change('TOGGLE', '', entry.id)" />
          <div>
            <strong :class="{ done: entry.done }">{{ entry.text }}</strong>
            <small>{{ entry.author }} · {{ dateText(entry.at) }}</small>
          </div>
        </article>
        <form v-if="editable" class="entry-form" @submit.prevent="change('ADD', newEntry)">
          <label>{{ selectedResource.type === 'BOARD' ? '新消息' : '新事项' }}
            <textarea v-model.trim="newEntry" rows="2" maxlength="1500" required />
          </label>
          <button class="button primary" type="submit" :disabled="busy">
            {{ selectedResource.type === 'BOARD' ? '发布消息' : '添加事项' }}
          </button>
        </form>
      </template>
    </section>
  </div>
  <section v-else-if="tab === 'members'" class="panel panel-pad">
    <h2>空间成员</h2>
    <div v-for="person in view.members" :key="person.account.id" class="entry between">
      <div><strong>{{ person.account.name }}</strong><small>{{ person.account.orgName }}</small></div>
      <div v-if="view.canManage && ['EDITOR', 'READER'].includes(person.role)" class="row">
        <select :aria-label="`${person.account.name}的角色`" :value="person.role" :disabled="busy"
          @change="changeMember(person.account.id, $event.target.value)">
          <option value="READER">只读成员</option><option value="EDITOR">编辑成员</option>
        </select>
        <button class="text-button danger" :disabled="busy" @click="changeMember(person.account.id, null)">移除</button>
      </div>
      <span v-else class="pill neutral">{{ memberRoles[person.role] }}</span>
    </div>
    <form v-if="view.canManage && view.inviteOptions.length" class="form-grid invite" @submit.prevent="changeMember(invited, inviteAs)">
      <label>本机构成员
        <select v-model="invited" required>
          <option disabled value="">选择可加入的账号</option>
          <option v-for="person in view.inviteOptions" :key="person.id" :value="person.id">{{ person.name }}</option>
        </select>
      </label>
      <label>角色<select v-model="inviteAs"><option value="READER">只读成员</option><option value="EDITOR">编辑成员</option></select></label>
      <button class="button primary" type="submit" :disabled="busy">添加成员</button>
    </form>
  </section>
  <section v-else-if="tab === 'share'" class="panel panel-pad stack">
    <SharePanel type="spaces" :id="view.space.id" :title="view.space.name" />
    <div v-if="view.canManage">
      <h2>访问记录 · {{ view.visits.length }} 次</h2>
      <p v-for="visit in view.visits" :key="visit.id">{{ visit.actor }} · {{ dateText(visit.at) }}</p>
      <h2>空间操作记录</h2>
      <p v-for="item in view.changes" :key="item.id">{{ dateText(item.at) }} · {{ item.actor }} · {{ eventTypes[item.action] }} · {{ item.target }} {{ item.before }} → {{ item.after }}</p>
    </div>
  </section>
  <section v-else class="panel panel-pad stack">
    <h2>设施区</h2>
    <dl class="facts">
      <dt>帮区</dt><dd>{{ view.space.band.id }} · {{ view.space.band.org }}</dd>
      <dt>模板版本</dt><dd>V{{ view.space.version }}</dd>
      <dt>设施</dt><dd>{{ view.space.facility.name }}</dd>
      <dt>运行节点</dt><dd>{{ view.space.facility.runtime }}</dd>
      <dt>存储</dt><dd>{{ view.space.facility.storage }}</dd>
      <dt>空间模式</dt><dd>{{ modes[view.space.mode].detail }}</dd>
    </dl>
    <Attachments :files="view.space.template.files" :path="`spaces/${view.space.id}`" />
    <h2>服务使用说明</h2><p class="preserve">{{ view.space.template.instructions }}</p>
    <h2>服务协议</h2><p class="preserve">{{ view.space.template.protocol }}</p>
  </section>
</template>
