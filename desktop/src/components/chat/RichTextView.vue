<script setup lang="ts">
import {computed} from 'vue'
import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'
const props=defineProps<{text:string}>()
const md=new MarkdownIt({html:false,breaks:true,linkify:false}).disable(['image','link'])
const html=computed(()=>DOMPurify.sanitize(md.render(props.text).replace(/(“[^”]*”|「[^」]*」)/g,'<span class="quote">$1</span>')))

</script><template><div class="prose" v-html="html"/></template>
<style>.prose p{margin:var(--gap) 0;white-space:normal}.prose em{color:var(--thought)}.prose .quote{color:var(--dialogue)}.prose blockquote{margin:6px 0;padding-left:14px;border-left:2px solid var(--primary)}</style>
