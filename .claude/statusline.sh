#!/bin/bash
input=$(cat)

# 1. Context Window Usage
ctx_pct=$(echo "$input" | jq -r '.context_window.used_percentage // 0')
ctx_used=$(echo "$input" | jq -r '.context_window.total_input_tokens + .context_window.total_output_tokens // 0')
ctx_max=$(echo "$input" | jq -r '.context_window.context_window_size // 0')

# 2. Model Info
model_name=$(echo "$input" | jq -r '.model.display_name // "Unknown Model"')

# 3. Cost Estimation
cost=$(echo "$input" | jq -r '.cost.total_cost_usd // 0')

# 4. Rate Limits
rate_5h=$(echo "$input" | jq -r '.rate_limits.five_hour.used_percentage // 0')
rate_7d=$(echo "$input" | jq -r '.rate_limits.seven_day.used_percentage // 0')

# 5. Project & Branch
project_dir=$(echo "$input" | jq -r '.workspace.project_dir')
if [ -d "$project_dir/.git" ]; then
    project_name=$(basename "$project_dir")
    branch_name=$(cd "$project_dir" && git branch --show-current 2>/dev/null)
else
    project_name="No Project"
    branch_name="No Branch"
fi

# Print out a 3-line status format
echo "🤖 Model: $model_name | 📁 Project: $project_name [$branch_name]"
echo "🧠 Context Window: ${ctx_pct}% used (${ctx_used}/${ctx_max} tokens)"
echo "💰 Session Cost: \$${cost} | ⏳ Rate Limits: 5h (${rate_5h}%) / 7d (${rate_7d}%)"
