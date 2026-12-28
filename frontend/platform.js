export const modes = {
  SHARED: { label: '共享', detail: '使用服务商的公共设施，空间内容按客户隔离。' },
  SEMI_PRIVATE: { label: '半私有', detail: '使用客户机构的运行和存储资源。服务商提出候选人，由客户确认每个人的权限。' },
  PRIVATE: { label: '全私有', detail: '使用客户机构的运行和存储资源，仅负责人和获授权的本机构成员可进入。' },
};

export const permissionLabels = { NONE: '不授权', READER: '只读', EDITOR: '可编辑' };
export const roles = { CUSTOMER: '客户', PROVIDER: '服务商', ADMIN: '平台管理员' };
export const statuses = { DRAFT: '草稿', PENDING: '待审核', REJECTED: '已驳回', PUBLISHED: '已上架', PAUSED: '已停用' };
export const memberRoles = { OWNER: '空间负责人', EDITOR: '编辑成员', READER: '只读成员', PROVIDER: '服务商协作者' };
export const resourceTypes = { DOCUMENT: '文档', BOARD: '消息板', TOOL: '事项工具' };
export const eventTypes = {
  INSTANCE_PAUSED: '停用实例', INSTANCE_ACTIVE: '恢复实例', INSTANCE_DELETED: '删除实例',
  GRANT: '授权', CHANGE: '改权', REVOKE: '撤权', RESOURCE_ASSIGN: '调整事项', RESOURCE_EDIT: '修改文档', RESOURCE_ADD: '新增内容', RESOURCE_TOGGLE: '切换事项状态',
  CREATED: '创建草稿', UPDATED: '修改配置', SUBMIT: '提交审核', WITHDRAW: '撤回审核',
  PAUSE: '停用服务', RESUME: '恢复上架', APPROVE: '审核通过并上架', REJECT: '审核驳回', SPACE_CREATED: '开通空间',
};

export function dateText(date) {
  return new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(date));
}

export async function api(path, method = 'GET', body) {
  const headers = { 'X-Local-Platform': '1' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const response = await fetch(`/api${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  if (response.status === 204) return;
  const data = await response.json();
  if (!response.ok) throw Object.assign(new Error(data.message || '本次操作失败，请检查输入后重试。'), { status: response.status });
  return data.data;
}
