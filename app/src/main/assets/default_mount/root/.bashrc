# Interactive shell configuration
# Sourced via ENV=$HOME/.shellrc set in /etc/profile.d/minis.sh.

# Common quality-of-life aliases.
alias ll='ls -alF'
alias la='ls -A'
alias l='ls -CF'
alias ..='cd ..'
alias ...='cd ../..'

# 工具链：sb = 沙盒状态，装东西不用记长命令。
alias sb='minis-sandbox status'
alias sbi='minis-sandbox install'
alias serve='python3 -m http.server 8000'
alias ports='ss -ltnp 2>/dev/null || netstat -ltnp'
