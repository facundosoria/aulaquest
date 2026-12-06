import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'app-Book-list',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './Book-list.component.html',
  styleUrl: './Book-list.component.css'
})
export class BookListComponent implements OnInit {
  constructor() { }

  ngOnInit(): void {
  }
}
