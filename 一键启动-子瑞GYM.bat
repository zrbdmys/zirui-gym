@echo off
title 子瑞GYM · 纯Java全栈智能健身系统
echo ========================================================================
echo   欢迎使用《子瑞GYM》纯 Java 全栈智能健身追踪系统
echo   正在启动内置 Spring Boot 服务端与 H2 数据库...
echo   启动完成后浏览器将自动打开: http://localhost:8088/home
echo ========================================================================
cd /d "%~dp0"
start "" http://localhost:8088/home
call .\mvnw.cmd spring-boot:run
pause
