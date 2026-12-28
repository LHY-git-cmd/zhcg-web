<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import Popconfirm from 'ant-design-vue/es/popconfirm';
import ConfigProvider from 'ant-design-vue/es/config-provider';
import UiIcon from './UiIcon.vue';
import SharePanel from './SharePanel.vue';
import Attachments from './Attachments.vue';
import ServiceForm from './ServiceForm.vue';
import FacilityPanel from './FacilityPanel.vue';
import OpenSpace from './OpenSpace.vue';
import SpacePanel from './SpacePanel.vue';
import { api, dateText, eventTypes, modes, resourceTypes, roles, statuses } from './platform';

const account = ref(null);
const accounts = ref([]);
const page = ref('catalog');
const services = ref([]);
const workbench = ref([]);
const spaces = ref([]);
const facilities = ref([]);
const activeService = ref(null);
const activeSpace = ref(null);
const editService = ref(null);
const activeReview = ref(null);
const reviewNote = ref('');
const search = ref('');
const modeFilter = ref('');
const statusFilter = ref('');
const facilityRecords = ref([]);
const openings = ref({});
const openingLabels = { ACTIVE: '可进入', PAUSED: '已停用', RESTRICTED: '需授权' };
const configKey = ref(0);
const pending = ref(false);
const notice = ref(null);
const accountMenu = ref(false);

const people = computed(() => accounts.value.filter(item => item.role === 'PROVIDER' && item.org === account.value?.org));
const nav = computed(() => {
  if (account.value?.role === 'ADMIN') return [['workbench', '审核中心', 'review'], ['catalog', '服务商城', 'shop'], ['facilities', '设施管理', 'server']];
  if (account.value?.role === 'PROVIDER') {
    return [['workbench', '服务管理', 'manage'], ['catalog', '服务商城', 'shop'], ['spaces', '协作空间', 'layers'], ['facilities', '设施管理', 'server']];
  }
  return [['catalog', '服务商城', 'shop'], ['spaces', '我的空间', 'layers'], ['facilities', '设施管理', 'server']];
});
const categoryIcons = new Map([['日常运维', 'repair'], ['项目协作', 'tasks'], ['文档管理', 'folder']]);
const topPage = computed(() => ({ detail: 'catalog', edit: 'workbench', review: 'workbench', space: 'spaces' })[page.value] || page.value);
const pageLabel = computed(() => nav.value.find(item => item[0] === topPage.value)?.[1] || '工作台');
const displayedServices = computed(() => {
  const query = search.value.trim().toLowerCase();
  return services.value.filter(service => (!modeFilter.value || service.template.mode === modeFilter.value)
    && [service.template.name, service.template.description, service.provider]
      .some(value => value.toLowerCase().includes(query)));
});
const displayedWorkbench = computed(() => workbench.value.filter(row => !statusFilter.value || row.service.status === statusFilter.value));
const counts = computed(() => ({
  DRAFT: workbench.value.filter(row => row.service.status === 'DRAFT').length,
  PENDING: workbench.value.filter(row => row.service.status === 'PENDING').length,
  PUBLISHED: workbench.value.filter(row => row.service.status === 'PUBLISHED').length,
  REJECTED: workbench.value.filter(row => row.service.status === 'REJECTED').length,
  PAUSED: workbench.value.filter(row => row.service.status === 'PAUSED').length,
}));

function message(text, type = 'success') {
  notice.value = { text, type };
}

async function perform(callback) {
  if (pending.value) return;
  pending.value = true;
  notice.value = null;
  try {
    await callback();
  } catch (error) {
    message(error.message || '操作失败，请稍后再试。', 'error');
  } finally {
    pending.value = false;
  }
}

async function loadOpenings() {
  const rows = account.value.role === 'CUSTOMER' ? await api('/openings') : [];
  openings.value = Object.fromEntries(rows.map(row => [row.serviceId, row]));
}

async function load(destination) {
  if (destination === 'catalog') {
    services.value = await api('/catalog');
    await loadOpenings();
  }
  if (destination === 'workbench') workbench.value = await api('/workbench');
  if (destination === 'spaces') spaces.value = await api('/spaces');
  if (destination === 'facilities') facilityRecords.value = await api('/facility-records');
  page.value = destination;
}

function clearLink() {
  if (location.hash) history.replaceState(null, '', location.pathname);
}

function navigate(destination) {
  clearLink();
  accountMenu.value = false;
  return perform(() => load(destination));
}

function selectAccount(id) {
  return perform(async () => {
    account.value = await api('/session', 'POST', { accountId: id });
    accountMenu.value = false;
    clearLink();
    page.value = '';
    activeReview.value = null;
    editService.value = null;
    activeService.value = null;
    activeSpace.value = null;
    statusFilter.value = account.value.role === 'ADMIN' ? 'PENDING' : '';
    search.value = '';
    modeFilter.value = '';
    await load(account.value.role === 'CUSTOMER' ? 'catalog' : 'workbench');
  });
}

function showService(service) {
  return perform(() => loadService(service));
}

async function loadService(service) {
  const detail = await api(`/catalog/${service.id}`);
  await loadOpenings();
  facilities.value = await api('/facilities');
  activeService.value = detail;
  configKey.value++;
  page.value = 'detail';
}

function openSpace(body) {
  return perform(async () => {
    const space = await api(`/catalog/${activeService.value.id}/spaces`, 'POST', body);
    await loadSpace(space.id);
    message('空间已就绪。');
  });
}

function applyFacility(body, reset) {
  return perform(async () => {
    await api('/facility-records', 'POST', body);
    reset();
    await load('facilities');
    message('申请已提交，请等待平台管理员审核。');
  });
}

function reviewFacility(id, body) {
  return perform(async () => {
    await api(`/facility-records/${id}/status`, 'POST', body);
    await load('facilities');
    message('设施状态已更新。');
  });
}

async function loadSpace(id) {
  activeSpace.value = await api(`/spaces/${id}/visits`, 'POST');
  page.value = 'space';
}

function changeInstance(space, state) {
  return perform(async () => {
    if (state === 'DELETED') await api(`/spaces/${space.id}`, 'DELETE');
    else await api(`/spaces/${space.id}/state`, 'PUT', { state });
    await load('spaces');
    message(state === 'DELETED' ? '空间已删除，原入口已失效。' : '实例状态已更新。');
  });
}

function refreshSpace() {
  const id = activeSpace.value?.space.id;
  if (!id) return;
  api(`/spaces/${id}`).then(view => {
    if (activeSpace.value?.space.id === id && page.value === 'space') activeSpace.value = view;
  }).catch(error => {
    if (activeSpace.value?.space.id === id && page.value === 'space') {
      activeSpace.value = null;
      page.value = '';
      message(error.message, 'error');
    }
  });
}

function showEditor(service = null) {
  return perform(async () => {
    facilities.value = await api('/facilities');
    editService.value = service;
    page.value = 'edit';
  });
}

function saveTemplate(template) {
  return perform(async () => {
    const id = editService.value?.id;
    await api(id ? `/workbench/${id}` : '/workbench', id ? 'PUT' : 'POST', template);
    statusFilter.value = '';
    await load('workbench');
    message('草稿已保存。');
  });
}

function showReview(row) {
  notice.value = null;
  activeReview.value = row;
  reviewNote.value = '';
  page.value = 'review';
}

function setStatus(service, action) {
  return perform(async () => {
    await api(`/workbench/${service.id}/status`, 'POST', { action, note: reviewNote.value });
    await load('workbench');
    message(`${eventTypes[action]}成功。`);
  });
}

function sharedRoute() {
  return location.hash.match(/^#\/(catalog|spaces)\/([a-zA-Z0-9-]+)$/);
}

function onHashChange() {
  const link = sharedRoute();
  if (link && account.value) perform(() => followLink(link));
}

onUnmounted(() => window.removeEventListener('hashchange', onHashChange));
onMounted(async () => {
  window.addEventListener('hashchange', onHashChange);
  await perform(async () => {
    const session = await api('/session');
    accounts.value = session.accounts;
    const link = sharedRoute();
    if (link && !session.current) {
      page.value = 'choose';
      return;
    }
    account.value = session.current || await api('/session', 'POST', { accountId: 'customer-a' });
    statusFilter.value = account.value.role === 'ADMIN' ? 'PENDING' : '';
    await load(account.value.role === 'CUSTOMER' ? 'catalog' : 'workbench');
    if (link) await followLink(link);
  });
});

async function followLink(link) {
  clearLink();
  activeSpace.value = null;
  if (page.value === 'space') await load('spaces');
  if (link[1] === 'spaces') await loadSpace(link[2]);
  else {
    // Retire the old form before following a shared link so a pending reload cannot discard a selection.
    if (page.value === 'detail') await load('catalog');
    await loadService({ id: link[2] });
  }
}

function chooseAccount(id) {
  const link = sharedRoute();
  return selectAccount(id).then(() => {
    if (account.value?.id === id && link) return perform(() => followLink(link));
  });
}
</script>

<template>
  <ConfigProvider :theme="{ token: { colorPrimary: '#c44806' } }">
  <div class="shell">
    <aside class="sidebar">
      <div class="brand">
        <img class="brand-mark" src="./brand.svg" alt="" />
        <div><strong>小服务平台</strong><small>构建与空间管理</small></div>
      </div>
      <nav aria-label="主导航">
        <button v-for="[id, label, icon] in nav" :key="id" :class="{ current: topPage === id }" :disabled="pending"
          :aria-current="topPage === id ? 'page' : undefined" @click="navigate(id)">
          <UiIcon :name="icon" />{{ label }}
        </button>
      </nav>
      <div class="local-info"><i></i><div><strong>本地运行</strong><small>独立账号与本地数据</small></div></div>
    </aside>
    <div class="main">
      <header class="topbar">
        <span class="breadcrumb">工作台 <span>/</span> <strong>{{ pageLabel }}</strong></span>
        <div v-if="account" class="account-area">
          <button class="account-trigger" :disabled="pending" :aria-expanded="accountMenu"
            aria-label="切换本地账号" @click="accountMenu = !accountMenu">
            <span class="avatar"><UiIcon name="person" /></span>
            <span class="account-text"><strong>{{ account.name }}</strong><small>{{ roles[account.role] }} · {{ account.orgName }}</small></span>
            <UiIcon class="chevron" name="down" />
          </button>
          <div v-if="accountMenu" class="account-menu">
            <div>切换本地账号</div>
            <button v-for="person in accounts" :key="person.id" :disabled="pending" :class="{ selected: account.id === person.id }"
              @click="selectAccount(person.id)">
              <span><strong>{{ person.name }}</strong><small>{{ roles[person.role] }} · {{ person.orgName }}</small></span>
              <UiIcon v-if="account.id === person.id" name="check" />
            </button>
          </div>
        </div>
      </header>

      <main class="content">
        <section v-if="page === 'choose'" class="panel panel-pad stack">
          <h2>选择本地账号后验证访问权限</h2>
          <button v-for="person in accounts" :key="person.id" class="button" :disabled="pending" @click="chooseAccount(person.id)">{{ person.name }} · {{ person.orgName }}</button>
        </section>
        <div v-if="notice" class="notice" :class="notice.type" role="status">
          <span>{{ notice.text }}</span><button class="text-button" aria-label="关闭提示" @click="notice = null"><UiIcon name="close" /></button>
        </div>
        <div v-if="!account && page !== 'choose'" class="empty">{{ pending ? '正在连接本地平台…' : '本地平台暂不可用。' }}</div>

        <template v-else-if="page === 'catalog'">
          <section class="hero">
            <div class="hero-copy"><h1>服务商城</h1><p>选择已上架的服务，为你的机构建立独立工作空间。</p>
              <button v-if="account.role === 'CUSTOMER'" class="button primary hero-button" @click="navigate('spaces')">打开我的空间 <UiIcon name="arrow" /></button>
            </div>
          </section>
          <div class="catalog-heading row between">
            <div class="row"><h2>可用服务</h2><p class="muted">共 {{ displayedServices.length }} 项</p></div>
            <label class="search"><UiIcon name="search" /><input v-model="search" aria-label="搜索服务" placeholder="搜索名称、简介或服务商" /></label>
          </div>
          <div class="segmented filters" aria-label="按空间模式筛选">
            <button :class="{ active: !modeFilter }" @click="modeFilter = ''">全部模式</button>
            <button v-for="(mode, id) in modes" :key="id" :class="{ active: modeFilter === id }" @click="modeFilter = id">{{ mode.label }}</button>
          </div>
          <div v-if="displayedServices.length" class="card-grid">
            <article v-for="service in displayedServices" :key="service.id" class="service-card panel">
              <div class="card-title">
                <span class="service-mark" :class="service.template.mode.toLowerCase()"><UiIcon :name="categoryIcons.get(service.template.category) || 'apps'" /></span>
                <div><h3>{{ service.template.name }}</h3><p class="card-category">{{ service.template.category }}</p></div>
                <span class="pill" :class="service.template.mode.toLowerCase()">{{ modes[service.template.mode].label }}</span>
              </div>
              <p class="card-description">{{ service.template.description }}</p>
              <div class="card-footer row between"><span>{{ service.provider }}</span>
                <span v-if="openings[service.id]" class="pill neutral">{{ openingLabels[openings[service.id].status] }}</span>
                <button class="text-button card-action" :disabled="pending" @click="showService(service)">查看服务 <UiIcon name="arrow" /></button>
              </div>
            </article>
          </div>
          <div v-else class="empty panel">没有符合条件的已上架服务。</div>
        </template>

        <template v-else-if="page === 'detail' && activeService">
          <button class="text-button back" @click="navigate('catalog')">← 返回服务商城</button>
          <div class="page-heading service-heading panel">
            <span class="service-mark" :class="activeService.template.mode.toLowerCase()"><UiIcon :name="categoryIcons.get(activeService.template.category) || 'apps'" /></span>
            <div><h1>{{ activeService.template.name }}</h1>
              <p>{{ activeService.provider }} · {{ activeService.template.category }}</p></div>
            <span class="pill" :class="activeService.template.mode.toLowerCase()">{{ modes[activeService.template.mode].label }}</span>
          </div>
          <div class="detail-grid">
            <section class="panel panel-pad stack">
              <div><h2>服务简介</h2><p class="preserve">{{ activeService.template.description }}</p></div>
              <div><h2>使用说明</h2><p class="preserve">{{ activeService.template.instructions }}</p></div>
              <div><h2>空间资源</h2>
                <div v-for="(resource, index) in activeService.template.resources" :key="index" class="entry between">
                  <strong>{{ resource.name }}</strong><span class="pill neutral">{{ resourceTypes[resource.type] }}{{ resource.shared ? ' · 公共只读' : '' }}</span>
                </div>
              </div>
              <div><h2>服务协议</h2><p class="preserve">{{ activeService.template.protocol }}</p></div>
              <SharePanel type="catalog" :id="activeService.id" :title="activeService.template.name" />
            </section>
            <OpenSpace :key="configKey" :account="account" :accounts="accounts" :service="activeService"
              :opening="openings[activeService.id]" :facilities="facilities" :pending="pending"
              @open="openSpace" @enter="id => perform(() => loadSpace(id))" @navigate="navigate" @reload="showService(activeService)" />
          </div>
        </template>

        <template v-else-if="page === 'workbench'">
          <div class="page-heading">
            <div><h1>{{ pageLabel }}</h1><p>{{ account.role === 'ADMIN' ? '核对服务配置，处理上架申请。' : '构建服务模板，提交审核并管理上架状态。' }}</p></div>
            <button v-if="account.role === 'PROVIDER'" class="button primary" :disabled="pending" @click="showEditor()">＋ 新建服务</button>
          </div>
          <div class="stat-grid">
            <button v-for="status in ['PENDING', 'PUBLISHED', 'DRAFT', 'REJECTED', 'PAUSED']" :key="status" class="panel stat"
              :class="{ selected: statusFilter === status }" @click="statusFilter = statusFilter === status ? '' : status">
              <span>{{ statuses[status] }}</span><strong>{{ counts[status] }}</strong>
            </button>
          </div>
          <section class="panel table-panel">
            <div class="table-heading row between"><h2>服务列表</h2>
              <select v-model="statusFilter" aria-label="服务状态">
                <option value="">全部状态</option>
                <option v-for="(label, value) in statuses" :key="value" :value="value">{{ label }}</option>
              </select>
            </div>
            <div v-if="displayedWorkbench.length" class="table-scroll">
              <table><thead><tr><th scope="col">服务</th><th scope="col">模式</th><th scope="col">状态</th><th scope="col">已开通空间</th><th scope="col">操作</th></tr></thead>
                <tbody><tr v-for="row in displayedWorkbench" :key="row.service.id">
                  <td><strong>{{ row.service.template.name }}</strong><small>{{ row.service.provider }}</small></td>
                  <td>{{ modes[row.service.template.mode].label }}</td>
                  <td><span class="pill" :class="row.service.status.toLowerCase()">{{ statuses[row.service.status] }}</span></td>
                  <td>{{ row.spaceCount }}</td>
                  <td><div class="row work-actions">
                    <button class="text-button" @click="showReview(row)">{{ account.role === 'ADMIN' && row.service.status === 'PENDING' ? '审核' : '详情' }}</button>
                    <template v-if="account.role === 'PROVIDER'">
                      <button v-if="['DRAFT', 'REJECTED', 'PAUSED'].includes(row.service.status)" class="text-button" :disabled="pending" @click="showEditor(row.service)">编辑</button>
                      <button v-if="['DRAFT', 'REJECTED'].includes(row.service.status)" class="text-button" :disabled="pending" @click="setStatus(row.service, 'SUBMIT')">提交审核</button>
                      <button v-if="row.service.status === 'PENDING'" class="text-button" :disabled="pending" @click="setStatus(row.service, 'WITHDRAW')">撤回</button>
                      <button v-if="row.service.status === 'PUBLISHED'" class="text-button danger" :disabled="pending" @click="setStatus(row.service, 'PAUSE')">停用</button>
                      <button v-if="row.service.status === 'PAUSED'" class="text-button" :disabled="pending" @click="setStatus(row.service, 'RESUME')">恢复上架</button>
                    </template>
                  </div></td>
                </tr></tbody>
              </table>
            </div>
            <div v-else class="empty">当前状态下没有服务。</div>
          </section>
        </template>

        <template v-else-if="page === 'edit'">
          <button class="text-button back" @click="navigate('workbench')">← 返回服务管理</button>
          <div class="page-heading"><div><h1>{{ editService ? '编辑服务' : '新建服务' }}</h1><p>保存草稿后，在服务列表提交审核。</p></div></div>
          <ServiceForm :key="editService?.id || 'new'" :service="editService" :people="people" :facilities="facilities" :pending="pending"
            @save="saveTemplate" @cancel="navigate('workbench')" />
        </template>

        <template v-else-if="page === 'review' && activeReview">
          <button class="text-button back" @click="navigate('workbench')">← 返回{{ pageLabel }}</button>
          <div class="page-heading">
            <div><h1>{{ activeReview.service.template.name }}</h1><p>{{ activeReview.service.provider }} · {{ modes[activeReview.service.template.mode].label }}</p></div>
            <span class="pill" :class="activeReview.service.status.toLowerCase()">{{ statuses[activeReview.service.status] }}</span>
          </div>
          <div class="detail-grid">
            <section class="panel panel-pad stack">
              <div><h2>简介</h2><p class="preserve">{{ activeReview.service.template.description }}</p></div>
              <div><h2>协议</h2><p class="preserve">{{ activeReview.service.template.protocol }}</p></div>
              <div><h2>使用说明</h2><p class="preserve">{{ activeReview.service.template.instructions }}</p></div>
              <div><h2>资源配置</h2>
                <div v-for="(resource, index) in activeReview.service.template.resources" :key="index" class="entry between">
                  <strong>{{ resource.name }}</strong><span class="pill neutral">{{ resourceTypes[resource.type] }}{{ resource.shared ? ' · 公共只读' : '' }}</span>
                </div>
              </div>
              <Attachments :files="activeReview.service.template.files" :path="`workbench/${activeReview.service.id}`" />
              <div><h2>权限 · 模板 V{{ activeReview.service.version }}</h2>
                <p v-if="activeReview.service.template.mode === 'SEMI_PRIVATE'">服务商候选人 · {{ accounts.filter(a => activeReview.service.template.collaborators.includes(a.id)).map(a => a.name).join('、') || '未指定' }}</p>
                <p>{{ modes[activeReview.service.template.mode].detail }}</p>
                <p>编辑成员{{ activeReview.service.template.editorMayWrite ? '可修改资源' : '仅可查看资源' }}。</p>
                <p v-if="activeReview.service.template.mode === 'SEMI_PRIVATE'">客户可授予的最高权限为{{ activeReview.service.template.providerMayWrite ? '编辑' : '只读' }}。</p>
              </div>
              <div v-if="account.role === 'PROVIDER'">
                <h2>客户与实例 · {{ activeReview.spaceCount }} 个 · 访问 {{ activeReview.visits }} 次</h2>
                <details v-for="item in activeReview.instances" :key="item.id" class="instance">
                  <summary>{{ item.orgName }} · {{ item.owner }} · {{ item.state === 'ACTIVE' ? '使用中' : '已停用' }} · 访问 {{ item.visits.length }} 次</summary>
                  <p>实例 {{ item.id }} · 模板 V{{ item.version }}</p>
                  <p>{{ item.facility }} · {{ item.band.id }}</p>
                  <p v-for="visit in item.visits" :key="visit.id">{{ dateText(visit.at) }} · {{ visit.actor }}</p>
                </details>
              </div>
            </section>
            <div class="stack">
              <section v-if="account.role === 'ADMIN' && activeReview.service.status === 'PENDING'" class="panel panel-pad">
                <h2>审核上架</h2>
                <label>审核意见<textarea v-model.trim="reviewNote" rows="3" placeholder="驳回时请填写具体原因" maxlength="500" /></label>
                <div class="row"><button class="button primary" :disabled="pending" @click="setStatus(activeReview.service, 'APPROVE')">通过并上架</button>
                  <button class="button danger" :disabled="pending || !reviewNote" @click="setStatus(activeReview.service, 'REJECT')">驳回</button></div>
              </section>
              <section class="panel panel-pad">
                <h2>操作记录</h2>
                <div v-for="event in activeReview.events" :key="event.id" class="entry">
                  <div><strong>{{ eventTypes[event.action] }}</strong><p v-if="event.note">{{ event.note }}</p>
                    <p v-if="event.target">{{ event.target }} · {{ event.before }} → {{ event.after }}</p>
                    <small>{{ event.actor }} · {{ dateText(event.at) }}</small></div>
                </div>
              </section>
            </div>
          </div>
        </template>

        <template v-else-if="page === 'spaces'">
          <div class="page-heading"><div><h1>{{ pageLabel }}</h1><p>{{ account.role === 'PROVIDER' ? '查看允许服务商协作的半私有空间。' : '访问你已开通或获准加入的服务空间。' }}</p></div></div>
          <div v-if="spaces.length" class="card-grid">
            <article v-for="space in spaces" :key="space.id" class="panel service-card">
              <div class="card-title"><span class="service-mark" :class="space.mode.toLowerCase()"><UiIcon name="layers" /></span>
                <div><h3>{{ space.name }}</h3><p class="card-category">{{ space.serviceName }}</p></div>
                <span class="pill" :class="space.mode.toLowerCase()">{{ modes[space.mode].label }}</span></div>
              <p class="card-description">{{ space.orgName }} · {{ dateText(space.createdAt) }}</p>
              <div class="card-footer row between">
                <template v-if="space.canManage">
                  <button class="text-button" :disabled="pending" @click="changeInstance(space, space.state === 'ACTIVE' ? 'PAUSED' : 'ACTIVE')">{{ space.state === 'ACTIVE' ? '停用实例' : '恢复实例' }}</button>
                  <Popconfirm title="删除后旧入口失效，原数据留在本地库，无法从界面恢复。" ok-text="确认删除" cancel-text="取消" @confirm="changeInstance(space, 'DELETED')">
                    <button class="text-button danger" :disabled="pending">删除实例</button>
                  </Popconfirm>
                </template>
                <button v-if="space.state === 'ACTIVE'" class="text-button card-action" :disabled="pending" @click="perform(() => loadSpace(space.id))">进入空间 <UiIcon name="arrow" /></button>
                <span v-else class="pill paused">已停用</span>
              </div>
            </article>
          </div>
          <div v-else class="panel empty"><h2>暂无可访问的空间</h2><p v-if="account.role === 'CUSTOMER'">先到服务商城开通一个服务。</p>
            <button v-if="account.role === 'CUSTOMER'" class="button primary" @click="navigate('catalog')">浏览服务</button>
          </div>
        </template>

        <template v-else-if="page === 'space' && activeSpace">
          <button class="text-button back" @click="navigate('spaces')">← 返回{{ pageLabel }}</button>
          <SpacePanel :key="activeSpace.space.id" :view="activeSpace" :accounts="accounts" @refresh="refreshSpace" @notice="message" />
        </template>

        <FacilityPanel v-else-if="page === 'facilities'" :records="facilityRecords" :account="account" :pending="pending"
          @apply="applyFacility" @review="reviewFacility" />
      </main>
    </div>
  </div>
  </ConfigProvider>
</template>
