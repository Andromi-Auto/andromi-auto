Automatic start now works with Android Auto 18.3.

- Android Auto is started through its own head unit server (needs root); the old route that Android Auto 18.3 refuses is only the backup
- The head unit server is stopped again when the session ends or Andromi quits
- Automatic start only runs while Andromi is open: a closed Andromi is never woken by the car's Bluetooth
- When the car's Bluetooth disconnects, Android Auto and Andromi close after a short delay
